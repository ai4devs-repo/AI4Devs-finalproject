package co.prestalab.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import co.prestalab.auth.service.SessionValidationService;
import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.UnauthorizedException;
import co.prestalab.shared.security.AuthenticatedUser;
import co.prestalab.shared.security.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class ActiveSessionInterceptorTest {

    @Mock
    private SessionValidationService sessions;

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private ActiveSessionInterceptor interceptor() {
        return new ActiveSessionInterceptor(sessions);
    }

    private static void authenticate(Role role) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject("7").build();
        SecurityContextHolder.getContext().setAuthentication(
                new SessionAuthenticationToken(new AuthenticatedUser(7L, role), 50L, jwt));
    }

    @Test
    void checksSessionAndAccountForEveryRoleOnEveryRequestIncludingReads() throws Exception {
        for (Role role : Role.values()) {
            authenticate(role);
            MockHttpServletRequest read = new MockHttpServletRequest("GET", "/api/equipment");

            assertThat(interceptor().preHandle(read, new MockHttpServletResponse(), new Object())).isTrue();
        }
        org.mockito.Mockito.verify(sessions, org.mockito.Mockito.times(3)).requireActiveSession(50L, 7L);
    }

    @Test
    void rejectionFromTheSessionCheckPropagatesSoTheRequestDoesNotContinue() {
        authenticate(Role.ESTUDIANTE);
        doThrow(new UnauthorizedException(ErrorCode.SESSION_INVALIDATED)).when(sessions)
                .requireActiveSession(50L, 7L);

        assertThatThrownBy(() -> interceptor().preHandle(new MockHttpServletRequest("GET", "/api/loans/mine"),
                new MockHttpServletResponse(), new Object())).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void anonymousRequestsAreNotCheckedHere() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("k", "anon",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(interceptor().preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), new Object()))
                .isTrue();
        verifyNoInteractions(sessions);
    }

    @Test
    void validatesWithTheSessionAndUserOfTheToken() throws Exception {
        authenticate(Role.ADMIN);

        interceptor().preHandle(new MockHttpServletRequest("GET", "/api/auth/me"), new MockHttpServletResponse(),
                new Object());

        verify(sessions).requireActiveSession(50L, 7L);
    }
}
