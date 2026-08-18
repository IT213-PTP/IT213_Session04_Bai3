package com.rikkei.etl.service;

import com.rikkei.etl.dto.IncidentExtraction;
import com.rikkei.etl.entity.IncidentReport;
import com.rikkei.etl.exception.IncidentValidationException;
import com.rikkei.etl.repository.IncidentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Service ETL bóc tách và xử lý phòng thủ tin nhắn sự cố từ tài xế.
 * Đã được Refactor đạt chuẩn Doanh nghiệp:
 * - Sanitizer loại bỏ Markdown Fence (` ```json ` ... ` ``` `).
 * - Defensive Validation thủ công chống dữ liệu rác/null.
 * - Quản lý Giao dịch chặt chẽ với @Transactional (Auto Rollback khi gặp ngoại lệ).
 * - Ghi Log chi tiết qua SLF4J kèm Context.
 */
@Service
public class IncidentETLService {

    private static final Logger log = LoggerFactory.getLogger(IncidentETLService.class);
    
    // Pattern kiểm tra biển số xe Việt Nam chuẩn (ví dụ: 29C-123.45, 51C-999.99)
    private static final Pattern LICENSE_PLATE_PATTERN = Pattern.compile("^[0-9]{2}[A-Z0-9]{1,2}-[0-9]{3,5}(\\.[0-9]{2})?$");
    private static final Set<String> VALID_URGENCIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final ChatModel chatModel;
    private final IncidentRepository repository;

    @Autowired
    public IncidentETLService(ChatModel chatModel, IncidentRepository repository) {
        this.chatModel = chatModel;
        this.repository = repository;
    }

    /**
     * Quy trình ETL bóc tách tin nhắn với Giao dịch và Kiểm chứng Phòng thủ.
     * @param rawMessage Tin nhắn thô từ tài xế
     * @return IncidentReport Entity đã được lưu thành công vào Cơ sở dữ liệu
     */
    @Transactional(rollbackFor = Exception.class)
    public IncidentReport processReport(String rawMessage) {
        log.info("[ETL START] Tiếp nhận tin nhắn sự cố thô: '{}'", rawMessage);

        if (rawMessage == null || rawMessage.trim().isEmpty()) {
            log.error("[ETL ERROR] Tin nhắn thô đầu vào bị rỗng hoặc null!");
            throw new IncidentValidationException("Tin nhắn sự cố đầu vào không được để rỗng");
        }

        try {
            // 1. Chuẩn bị Prompt & Format Instructions
            BeanOutputConverter<IncidentExtraction> converter = new BeanOutputConverter<>(IncidentExtraction.class);
            String formatInstructions = converter.getFormatInstructions();
            
            String promptText = """
                    Bạn là Chuyên gia trích xuất dữ liệu Logistics.
                    Hãy bóc tách thông tin từ tin nhắn sự cố sau:
                    ---
                    %s
                    ---
                    
                    RÀNG BUỘC NGHIÊM NGẶT:
                    1. Trả về đúng định dạng JSON thô. Không bọc trong ```json hoặc bất kỳ ký tự markdown nào.
                    2. Trường orderCode và licensePlate là bắt buộc.
                    
                    %s
                    """.formatted(rawMessage, formatInstructions);

            Prompt prompt = new Prompt(promptText);

            // 2. Gọi LLM
            log.debug("[ETL LLM CALL] Đang gửi Prompt tới mô hình AI...");
            String rawResponse = chatModel.call(prompt).getResult().getOutput().getContent();
            log.info("[ETL LLM RESPONSE] AI phản hồi thô: '{}'", rawResponse);

            // 3. Xử lý làm sạch chuỗi phản hồi (Clean Markdown Fences)
            String cleanedJson = cleanMarkdownFences(rawResponse);
            log.debug("[ETL CLEANED JSON] JSON sau khi làm sạch: '{}'", cleanedJson);

            // 4. Deserialize sang DTO
            IncidentExtraction dto = converter.convert(cleanedJson);
            log.info("[ETL DTO PARSED] Bóc tách DTO thành công: {}", dto);

            // 5. Kiểm chứng dữ liệu phòng thủ (Defensive Validation)
            validateExtractionDto(dto);

            // 6. Ánh xạ DTO sang JPA Entity
            IncidentReport entity = new IncidentReport();
            entity.setOrderCode(dto.orderCode().trim());
            entity.setLicensePlate(dto.licensePlate().trim().toUpperCase());
            entity.setIncidentType(dto.incidentType() != null ? dto.incidentType().trim() : "OTHER");
            entity.setUrgency(dto.urgency().trim().toUpperCase());

            // 7. Lưu vào DB trong Transaction
            IncidentReport savedEntity = repository.save(entity);
            log.info("[ETL SUCCESS] Lưu thông tin sự cố thành công vào DB với ID: {}", savedEntity.getId());
            return savedEntity;

        } catch (IncidentValidationException e) {
            log.error("[ETL VALIDATION FAILED] Dữ liệu AI bóc tách vi phạm quy tắc nghiệp vụ: {}. Kích hoạt ROLLBACK GIAO DỊCH!", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("[ETL EXCEPTION] Lỗi không xác định trong quá trình ETL: {}. Kích hoạt ROLLBACK GIAO DỊCH!", e.getMessage(), e);
            throw new IncidentValidationException("Lỗi hệ thống trong quá trình ETL: " + e.getMessage(), e);
        }
    }

    /**
     * Helper làm sạch Markdown Code Block trong phản hồi của LLM
     */
    public String cleanMarkdownFences(String input) {
        if (input == null) return "";
        String trimmed = input.trim();
        
        // Match ```json ... ``` or ``` ... ```
        if (trimmed.startsWith("```")) {
            trimmed = trimmed.replaceAll("^```[a-zA-Z]*\\s*", "");
            trimmed = trimmed.replaceAll("\\s*```$", "");
        }
        return trimmed.trim();
    }

    /**
     * Kiểm chứng dữ liệu phòng thủ thủ công (Defensive Validation)
     */
    public void validateExtractionDto(IncidentExtraction dto) {
        if (dto == null) {
            throw new IncidentValidationException("DTO bóc tách từ AI bị null!");
        }

        // 1. Kiểm tra orderCode không được rỗng
        if (dto.orderCode() == null || dto.orderCode().trim().isEmpty()) {
            throw new IncidentValidationException("Mã đơn hàng (orderCode) bị null hoặc rỗng từ phản hồi AI!");
        }

        // 2. Kiểm tra licensePlate không được rỗng
        if (dto.licensePlate() == null || dto.licensePlate().trim().isEmpty()) {
            throw new IncidentValidationException("Biển số xe (licensePlate) bị null hoặc rỗng từ phản hồi AI!");
        }
        
        // 3. Kiểm tra định dạng biển số xe bằng Regular Expression
        String cleanPlate = dto.licensePlate().trim().toUpperCase();
        if (!LICENSE_PLATE_PATTERN.matcher(cleanPlate).matches()) {
            log.warn("[DEFENSIVE WARN] Biển số xe '{}' không thuộc định dạng tiêu chuẩn (XXY-ZZZ.ZZ), cảnh báo nhưng tiếp tục!", cleanPlate);
        }

        // 4. Kiểm tra Urgency hợp lệ trong danh sách Enum (LOW, MEDIUM, HIGH, CRITICAL)
        if (dto.urgency() == null || !VALID_URGENCIES.contains(dto.urgency().trim().toUpperCase())) {
            throw new IncidentValidationException("Mức độ khẩn cấp (urgency) '%s' không hợp lệ. Phải thuộc danh sách: %s"
                    .formatted(dto.urgency(), VALID_URGENCIES));
        }
    }
}
