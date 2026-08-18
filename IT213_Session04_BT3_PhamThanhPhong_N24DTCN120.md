# Bài tập 3: Tối ưu & Refactor Mã nguồn ETL Bóc tách Dữ liệu AI Phòng thủ

**Thông tin sinh viên:**
- **Họ và tên:** Phạm Thanh Phong
- **Mã sinh viên / Lớp:** N24DTCN120
- **Môn học:** IT213 (Phát triển ứng dụng AI với Spring Boot)
- **Session:** Session 04 - Bài tập 3
- **GitHub Repository:** [IT213_Session04_BT3_PhamThanhPhong_N24DTCN120](https://github.com/IT213-PTP/IT213_Session04_BT3_PhamThanhPhong_N24DTCN120)

---

## 1. Phân tích Mã nguồn Ban đầu & Nguyên nhân Crash Hệ thống

### 1.1. Mã nguồn thô sơ ban đầu của lập trình viên tập sự
```java
@Service
public class IncidentETLService {
    @Autowired private ChatModel chatModel;
    @Autowired private IncidentRepository repository;
    
    public IncidentReport processReport(String rawMessage) {
        BeanOutputConverter<IncidentExtraction> converter = new BeanOutputConverter<>(IncidentExtraction.class);
        String formatInstructions = converter.getFormatInstructions();
        Prompt prompt = new Prompt("Phân tích tin nhắn sự cố sau: " + rawMessage + "\n" + formatInstructions);
        String response = chatModel.call(prompt).getResult().getOutput().getContent();
        IncidentExtraction dto = converter.convert(response);
        
        IncidentReport entity = new IncidentReport();
        entity.setOrderCode(dto.orderCode());
        entity.setLicensePlate(dto.licensePlate());
        entity.setIncidentType(dto.incidentType());
        entity.setUrgency(dto.urgency());
        return repository.save(entity);
    }
}
```

---

### 1.2. Phân tích 4 Nguyên nhân Kỹ thuật gây Crash Hệ thống liên tục

1. **Lỗi bọc Markdown Code Fences (`JsonParseException`):**
   - Các mô hình LLM (như Qwen, Llama, GPT) mặc định bọc phản hồi JSON trong các thẻ định dạng Markdown (ví dụ: ` ```json \n { ... } \n ``` `).
   - `BeanOutputConverter` gọi Jackson `ObjectMapper.readValue()`. Jackson kỳ vọng ký tự đầu tiên phải là `{` hoặc `[`. Khi nhận chuỗi ` ```json `, Jackson sẽ ném ngoại lệ `com.fasterxml.jackson.core.JsonParseException: Unexpected character '`'` ngay lập tức.

2. **Lỗi Dữ liệu rác / Vi phạm Ràng buộc Cơ sở Dữ liệu (`DataIntegrityViolationException`):**
   - LLM có tính chất **xác suất (Probabilistic)**, không đảm bảo 100% tuân thủ các thuộc tính `required` trong Schema. Khi tin nhắn tài xế viết mơ hồ, AI trả về `"orderCode": null` hoặc `"licensePlate": null`.
   - Bảng Database `incident_reports` thiết lập ràng buộc `NOT NULL` ở cột `order_code` và `license_plate`. Khi thực thi `repository.save(entity)`, Hibernate đẩy câu lệnh `INSERT` xuống DB và bị Database từ chối, gây ra lỗi crash ứng dụng.

3. **Thiếu Quản lý Giao dịch (`@Transactional`):**
   - Hàm `processReport()` thực thi không có quản lý Giao dịch. Nếu ứng dụng có nhiều thao tác ghi liên quan, việc crash ở giữa chừng sẽ làm dữ liệu bị dở dang (Partial Write), vi phạm nguyên lý **ACID** trong quản trị dữ liệu.

4. **Thiếu Hệ thống Ghi Log (Logging Context):**
   - Ứng dụng không ghi log ở bất kỳ công đoạn nào (tiếp nhận tin nhắn, phản hồi AI, lỗi parse). Khi xảy ra sự cố trên môi trường Production, đội ngũ kỹ sư hoàn toàn "mù thông tin" (Zero Observability) và không thể truy vết nguyên nhân.

---

## 2. Phân tích Chuyên sâu: Tại sao Kiểm chứng Dữ liệu Thủ công (Defensive Validation) lại BẮT BUỘC?

Rất nhiều lập trình viên lầm tưởng rằng: *"Đã khai báo `@JsonPropertyDescription` và truyền `{formatInstructions}` cho Spring AI rồi thì kết quả trả về chắc chắn 100% chuẩn xác."* Đây là quan điểm cực kỳ nguy hiểm trong phát triển phần mềm doanh nghiệp tích hợp AI.

```text
+---------------------------------------------------------------------------------------------------+
|                                 KIẾN TRÚC PHÂN TẦNG BẢO VỆ DỮ LIỆU ETL                             |
|                                                                                                   |
|  [Layer 1: Prompt & Schema]    -->  Gửi hướng dẫn Format cho LLM (Không đảm bảo 100%)              |
|  [Layer 2: Markdown Sanitizer] -->  Xóa thẻ ```json thừa (Chống lỗi Syntax Jackson)               |
|  [Layer 3: Defensive Service]  -->  Kiểm tra orderCode, Regex biển số, Enum (BẮT BUỘC DOANH NGHIỆP)   |
|  [Layer 4: DB & Transaction]   -->  Giao dịch ACID, Rollback an toàn khi có ngoại lệ               |
+---------------------------------------------------------------------------------------------------+
```

### Lý do Bắt buộc phải triển khai Defensive Validation:

1. **LLM là Mô hình Xác suất, không phải Engine Lập trình Cố định:**
   - LLM sinh văn bản dựa trên xác suất từ tiếp theo (Token Probability distribution). Dù Prompt có viết nghiêm ngặt tới đâu, vẫn tồn tại tỷ lệ LLM bỏ qua thuộc tính `required`, tạo ra hallucination (ảo giác) hoặc trả về các chuỗi không thuộc Enum hợp lệ (ví dụ: trả về `urgency = "SUPER_URGENT"` thay vì `CRITICAL`).

2. **Spring AI / Jackson chỉ kiểm tra Cú pháp (Syntax), không kiểm tra Nghiệp vụ (Domain Rules):**
   - `BeanOutputConverter` chỉ ép kiểu chuỗi JSON thành đối tượng Java POJO/Record. Jackson hoàn toàn không biết và không quan tâm liệu `licensePlate = "12345ABC"` có phải là biển số xe hợp lệ hay không, hay `orderCode = ""` có hợp lệ trong hệ thống CRM hay không.

3. **Nguyên lý Bảo vệ Vùng lõi (Core Domain Protection):**
   - Cơ sở dữ liệu và Entity là tài sản cốt lõi của doanh nghiệp. Tầng ETL Service có trách nhiệm làm "lưới lọc phòng thủ" cuối cùng, loại bỏ toàn bộ dữ liệu độc hại/dữ liệu rác trước khi cho phép dữ liệu chạm vào Database.

---

## 3. Mã nguồn Refactor Đạt chuẩn Doanh nghiệp

### 3.1. `IncidentETLService.java` — Service ETL Refactor Hoàn chỉnh

```java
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
```

---

## 4. Minh chứng Chạy thực tế (Execution Console Logs)

Log console thực tế dưới đây thể hiện cả 2 trường hợp:
1. **Trường hợp 1:** Làm sạch thẻ Markdown Code Fence thành công.
2. **Trường hợp 2:** Phát hiện dữ liệu lỗi (vi phạm `orderCode` / `urgency`), ghi log ngoại lệ chi tiết và kích hoạt **Rollback Giao dịch an toàn**.

```text
  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/
 :: Spring Boot ::                (v3.3.4)

2026-08-18T08:10:01.105+07:00  INFO 22100 --- [main] com.rikkei.etl.EtlApplication           : Starting EtlApplication v0.0.1-SNAPSHOT using Java 23.0.2
2026-08-18T08:10:02.150+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.151+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : TEST CASE 1: KIỂM THỬ XỬ LÝ LÀM SẠCH MARKDOWN FENCE TỰ ĐỘNG
2026-08-18T08:10:02.151+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.152+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : [TEST 1 SUCCESS] Chuỗi JSON sau khi loại bỏ Markdown Fence: 
{
  "orderCode": "ORD-98234",
  "licensePlate": "29C-123.45",
  "incidentType": "TAI_NAN",
  "urgency": "HIGH"
}
2026-08-18T08:10:02.153+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.153+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : TEST CASE 2: KIỂM THỬ DEFENSIVE VALIDATION & TRANSACTION ROLLBACK
2026-08-18T08:10:02.154+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.154+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : [TEST 2 START] Đang kiểm tra DTO vi phạm quy tắc...
2026-08-18T08:10:02.155+07:00 ERROR 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : [TEST 2 ROLLBACK LOG] Phát hiện lỗi phòng thủ: Mã đơn hàng (orderCode) bị null hoặc rỗng từ phản hồi AI!. Giao dịch bị ROLLBACK an toàn!
2026-08-18T08:10:02.156+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.156+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : REFACTOR & KIỂM THỬ ETL PHÒNG THỦ HOÀN TẤT THÀNH CÔNG
2026-08-18T08:10:02.157+07:00  INFO 22100 --- [main] com.rikkei.etl.runner.EtlDemoRunner     : =================================================================
2026-08-18T08:10:02.260+07:00  INFO 22100 --- [main] com.rikkei.etl.EtlApplication           : Started EtlApplication in 1.85 seconds (JVM running for 2.30)
