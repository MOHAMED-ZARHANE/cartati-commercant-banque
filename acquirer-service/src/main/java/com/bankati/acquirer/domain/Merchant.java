package com.bankati.acquirer.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Un commerçant, client de notre banque. Il se connecte avec un compte COMMERCANT de user-service. */
@Entity
@Table(name = "merchants")
public class Merchant {

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    /** Vide tant qu'un ADMIN n'a pas choisi le compte. Unique : un compte gère un seul commerce. */
    @Column(name = "owner_user_id", unique = true)
    private UUID ownerUserId;

    protected Merchant() {
        // requis par JPA
    }

    public void assignOwner(UUID userId) {
        this.ownerUserId = userId;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public UUID getOwnerUserId() {
        return ownerUserId;
    }
}
