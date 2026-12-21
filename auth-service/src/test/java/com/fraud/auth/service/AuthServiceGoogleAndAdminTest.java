package com.fraud.auth.service;

import com.fraud.auth.client.BankServiceClient;
import com.fraud.auth.dto.AuthResponse;
import com.fraud.auth.dto.LoginRequest;
import com.fraud.auth.entity.User;
import com.fraud.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceGoogleAndAdminTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private BankServiceClient bankServiceClient;

    @Mock
    private RestTemplate restTemplate;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, jwtService, bankServiceClient, restTemplate);
        ReflectionTestUtils.setField(authService, "googleClientId", "test-google-client-id.apps.googleusercontent.com");
        ReflectionTestUtils.setField(authService, "adminEmailsConfig", "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com");
    }

    @Test
    void grantsAdminRoleOnLoginForThoranikaAndDeepika() {
        User thoranika = User.builder()
                .id(1L).name("Thoranika").email("thoranika@gmail.com")
                .password("encoded").upiId("thoranika@upi").role("ROLE_USER")
                .build();

        when(userRepository.findByEmail("thoranika@gmail.com")).thenReturn(Optional.of(thoranika));
        when(passwordEncoder.matches("Admin@12345", "encoded")).thenReturn(true);
        when(jwtService.generateToken(eq("thoranika@gmail.com"), eq("ROLE_ADMIN"), eq("Thoranika"), eq("thoranika@upi")))
                .thenReturn("jwt-admin-token");
        when(jwtService.generateRefreshToken("thoranika@gmail.com")).thenReturn("refresh-token");

        LoginRequest req = new LoginRequest();
        req.setEmail("thoranika@gmail.com");
        req.setPassword("Admin@12345");

        AuthResponse res = authService.login(req);

        assertEquals("ROLE_ADMIN", res.getRole());
        assertEquals("jwt-admin-token", res.getToken());
        verify(userRepository).save(argThat(u -> "ROLE_ADMIN".equals(u.getRole())));
    }

    @Test
    void googleLoginProvisionsNewAdminAndBankAccountForDeepika() {
        Map<String, Object> tokenInfo = Map.of(
                "aud", "test-google-client-id.apps.googleusercontent.com",
                "email", "deepika@gmail.com",
                "email_verified", "true",
                "name", "Deepika Admin"
        );

        when(restTemplate.getForObject(anyString(), eq(Map.class), eq("valid-id-token"))).thenReturn(tokenInfo);
        when(userRepository.findByEmail("deepika@gmail.com")).thenReturn(Optional.empty());
        when(userRepository.existsByEmail("deepika@gmail.com")).thenReturn(false);
        when(userRepository.existsByUpiId(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-random");
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(jwtService.generateToken(eq("deepika@gmail.com"), eq("ROLE_ADMIN"), eq("Deepika Admin"), anyString()))
                .thenReturn("google-admin-jwt");
        when(jwtService.generateRefreshToken("deepika@gmail.com")).thenReturn("google-refresh");

        AuthResponse res = authService.googleLogin("valid-id-token");

        assertEquals("deepika@gmail.com", res.getEmail());
        assertEquals("ROLE_ADMIN", res.getRole());
        assertEquals("google-admin-jwt", res.getToken());
        verify(bankServiceClient).createBankAccount(eq("deepika@gmail.com"), anyString());
    }
}
