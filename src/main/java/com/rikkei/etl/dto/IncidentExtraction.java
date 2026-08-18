package com.rikkei.etl.dto;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * Java Record DTO bóc tách dữ liệu sự cố từ LLM.
 */
public record IncidentExtraction(
        @JsonPropertyDescription("Mã đơn hàng liên quan tới sự cố (ví dụ: ORD-98234)")
        String orderCode,

        @JsonPropertyDescription("Biển số xe xảy ra sự cố (ví dụ: 29C-123.45)")
        String licensePlate,

        @JsonPropertyDescription("Loại sự cố logistics (TAI_NAN, HONG_XE, TRE_HANG, KHAC)")
        String incidentType,

        @JsonPropertyDescription("Mức độ khẩn cấp (LOW, MEDIUM, HIGH, CRITICAL)")
        String urgency
) {}
