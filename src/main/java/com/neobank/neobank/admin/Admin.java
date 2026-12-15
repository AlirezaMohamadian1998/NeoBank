package com.neobank.neobank.admin;

import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// Only the identity: the password comes from AdminProperties, and rows are added by AdminSeeder
@Entity
@Getter
@Table(name = "admins")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Admin extends BaseEntity {

    @Column(unique = true, nullable = false, updatable = false, length = 254)
    private String email;
}
