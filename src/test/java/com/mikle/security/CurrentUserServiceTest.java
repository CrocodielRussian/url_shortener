package com.mikle.security;

import com.mikle.model.User;
import com.mikle.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CurrentUserServiceTest {
    private static final String SUBJECT = "subject-123";
    private final UserRepository users = mock(UserRepository.class);
    private final CurrentUserService service = new CurrentUserService(users);

    @Test
    void resolvesExistingUserBySubjectEvenIfTheTokenUsernameChanged() {
        User stored = new User();
        stored.setUsername("old-name");
        stored.setKeycloakSubject(SUBJECT);
        when(users.findByKeycloakSubject(SUBJECT)).thenReturn(Optional.of(stored));

        assertThat(service.getCurrentUser(authentication("new-name"))).isSameAs(stored);
        verify(users).findByKeycloakSubject(SUBJECT);
        verifyNoMoreInteractions(users);
    }

    @Test
    void linksLegacyUserByUsernameAndKeepsItsIdentity() {
        User legacy = new User();
        legacy.setId(42L);
        legacy.setUsername("existing");
        when(users.findByUsername("existing")).thenReturn(Optional.of(legacy));
        when(users.save(legacy)).thenReturn(legacy);

        User linked = service.getCurrentUser(authentication("existing"));

        assertThat(linked).isSameAs(legacy);
        assertThat(linked.getId()).isEqualTo(42L);
        assertThat(linked.getKeycloakSubject()).isEqualTo(SUBJECT);
        verify(users).save(legacy);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "new-user"})
    void provisionsUserWithPreferredUsernameOrSubject(String preferredUsername) {
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        User provisioned = service.getCurrentUser(authentication(preferredUsername));

        String expectedUsername = preferredUsername == null || preferredUsername.isBlank()
                ? SUBJECT : "new-user";
        assertThat(provisioned.getUsername()).isEqualTo(expectedUsername);
        assertThat(provisioned.getKeycloakSubject()).isEqualTo(SUBJECT);
        verify(users).save(provisioned);
    }

    private JwtAuthenticationToken authentication(String preferredUsername) {
        Jwt.Builder token = Jwt.withTokenValue("test-token").header("alg", "none").subject(SUBJECT);
        if (preferredUsername != null) {
            token.claim("preferred_username", preferredUsername);
        }
        return new JwtAuthenticationToken(token.build());
    }
}
