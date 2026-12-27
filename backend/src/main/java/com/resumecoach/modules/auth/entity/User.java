package com.resumecoach.modules.auth.entity;

import java.time.OffsetDateTime;

public class User {

    private Long id;
    private String email;
    private String passwordHash;
    private Integer balanceCredits;
    private Integer frozenCredits;
    private Integer version;
    private OffsetDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public Integer getBalanceCredits() {
        return balanceCredits;
    }

    public void setBalanceCredits(Integer balanceCredits) {
        this.balanceCredits = balanceCredits;
    }

    public Integer getFrozenCredits() {
        return frozenCredits;
    }

    public void setFrozenCredits(Integer frozenCredits) {
        this.frozenCredits = frozenCredits;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
