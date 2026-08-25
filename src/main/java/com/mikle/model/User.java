package com.mikle.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "keycloak_subject", unique = true)
    private String keycloakSubject;

    @Column(unique = true)
    private String username;

    @Column
    private String password;
}
