package com.cerberus.gateway.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "certificates")
public class CertificateEntity {

    @Id
    @Column(name = "common_name")
    private String commonName;

    @Column(name = "serial_number")
    private String serialNumber;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "revoked", nullable = false)
    private int revoked;

    public CertificateEntity() {}

    public CertificateEntity(String commonName, String serialNumber,
                             LocalDateTime issuedAt, LocalDateTime expiresAt) {
        this.commonName = commonName;
        this.serialNumber = serialNumber;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.revoked = 0;
    }

    public String getCommonName() { return commonName; }
    public void setCommonName(String commonName) { this.commonName = commonName; }
    public String getSerialNumber() { return serialNumber; }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    public LocalDateTime getIssuedAt() { return issuedAt; }
    public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public int getRevoked() { return revoked; }
    public void setRevoked(int revoked) { this.revoked = revoked; }
    public boolean isRevoked() { return revoked == 1; }
}
