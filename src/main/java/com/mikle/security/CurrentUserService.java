package com.mikle.security;

import com.mikle.model.User;
import com.mikle.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CurrentUserService {

    private final UserRepository userRepository;

    @Transactional
    public User getCurrentUser(Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new IllegalStateException("Expected a Keycloak JWT principal");
        }

        return userRepository.findByKeycloakSubject(jwt.getSubject())
                .orElseGet(() -> linkOrProvision(jwt));
    }

    private User linkOrProvision(Jwt jwt) {
        String username = jwt.getClaimAsString("preferred_username");
        String resolvedUsername =
                username == null || username.isBlank() ? jwt.getSubject() : username;

        return userRepository.findByUsername(resolvedUsername)
                .filter(user -> user.getKeycloakSubject() == null)
                .map(user -> {
                    user.setKeycloakSubject(jwt.getSubject());
                    return userRepository.save(user);
                })
                .orElseGet(() -> {
                    User user = new User();
                    user.setKeycloakSubject(jwt.getSubject());
                    user.setUsername(resolvedUsername);
                    return userRepository.save(user);
                });
    }
}