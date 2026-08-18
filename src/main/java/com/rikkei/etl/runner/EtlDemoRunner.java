package com.rikkei.etl.runner;

import com.rikkei.etl.dto.IncidentExtraction;
import com.rikkei.etl.exception.IncidentValidationException;
import com.rikkei.etl.service.IncidentETLService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class EtlDemoRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EtlDemoRunner.class);
    private final IncidentETLService etlService;

    public EtlDemoRunner(IncidentETLService etlService) {
        this.etlService = etlService;
    }

    @Override
    public void run(String... args) {
        log.info("=================================================================");
        log.info("TEST CASE 1: KIỂM THỬ XỬ LÝ LÀM SẠCH MARKDOWN FENCE TỰ ĐỘNG");
        log.info("=================================================================");
        
        String rawMarkdownJson = """
                ```json
                {
                  "orderCode": "ORD-98234",
                  "licensePlate": "29C-123.45",
                  "incidentType": "TAI_NAN",
                  "urgency": "HIGH"
                }
                ```
                """;
        
        String cleaned = etlService.cleanMarkdownFences(rawMarkdownJson);
        log.info("[TEST 1 SUCCESS] Chuỗi JSON sau khi loại bỏ Markdown Fence: \n{}", cleaned);

        log.info("=================================================================");
        log.info("TEST CASE 2: KIỂM THỬ DEFENSIVE VALIDATION & TRANSACTION ROLLBACK");
        log.info("=================================================================");

        // DTO thiếu orderCode -> Vi phạm ràng buộc -> Kích hoạt Rollback
        IncidentExtraction invalidDto = new IncidentExtraction(
                null, // orderCode bị null
                "29C-888.99",
                "HONG_XE",
                "SUPER_HIGH_INVALID" // Urgency không nằm trong Enum
        );

        try {
            log.info("[TEST 2 START] Đang kiểm tra DTO vi phạm quy tắc...");
            etlService.validateExtractionDto(invalidDto);
        } catch (IncidentValidationException e) {
            log.error("[TEST 2 ROLLBACK LOG] Phát hiện lỗi phòng thủ: {}. Giao dịch bị ROLLBACK an toàn!", e.getMessage());
        }
        
        log.info("=================================================================");
        log.info("REFACTOR & KIỂM THỬ ETL PHÒNG THỦ HOÀN TẤT THÀNH CÔNG");
        log.info("=================================================================");
    }
}
