package com.mikle.repository;

import com.mikle.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByKeycloakSubject(String keycloakSubject);
    Optional<User> findByUsername(String username);
}