package com.rikkei.etl.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "incident_reports")
public class IncidentReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_code", nullable = false, length = 50)
    private String orderCode;

    @Column(name = "license_plate", nullable = false, length = 20)
    private String licensePlate;

    @Column(name = "incident_type", nullable = false, length = 50)
    private String incidentType;

    @Column(name = "urgency", nullable = false, length = 20)
    private String urgency;

    public IncidentReport() {
    }

    public Long getId() { return id; }
    public String getOrderCode() { return orderCode; }
    public void setOrderCode(String orderCode) { this.orderCode = orderCode; }
    public String getLicensePlate() { return licensePlate; }
    public void setLicensePlate(String licensePlate) { this.licensePlate = licensePlate; }
    public String getIncidentType() { return incidentType; }
    public void setIncidentType(String incidentType) { this.incidentType = incidentType; }
    public String getUrgency() { return urgency; }
    public void setUrgency(String urgency) { this.urgency = urgency; }

    @Override
    public String toString() {
        return "IncidentReport{" +
                "id=" + id +
                ", orderCode='" + orderCode + '\'' +
                ", licensePlate='" + licensePlate + '\'' +
                ", incidentType='" + incidentType + '\'' +
                ", urgency='" + urgency + '\'' +
                '}';
    }
}
