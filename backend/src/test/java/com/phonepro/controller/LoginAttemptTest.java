package com.phonepro.controller;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.LoginRequestDto;
import com.phonepro.security.JwtService;
import com.phonepro.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class LoginAttemptTest {
 private AuthController controller() {
  UserRepository users=mock(UserRepository.class);
  when(users.findByUsername(anyString())).thenReturn(Optional.empty());
  when(users.findByPhone(anyString())).thenReturn(Optional.empty());
  return new AuthController(mock(LicensingService.class), mock(EmailVerificationService.class), users,
      mock(StoreRepository.class), mock(PasswordEncoder.class), mock(JwtService.class), mock(ProvisioningService.class));
 }
 @Test void defaultStillLocksAfterFiveFailures() {
  System.clearProperty("phonepro.test.unlimited-login");
  var c=controller(); var req=new LoginRequestDto("test", "wrong");
  for(int i=0;i<5;i++) assertEquals(400,c.login(req).getStatusCode().value());
  assertEquals(429,c.login(req).getStatusCode().value());
 }
 @Test void optInTestModeDoesNotLock() {
  System.setProperty("phonepro.test.unlimited-login", "true");
  try {
   var c=controller(); var req=new LoginRequestDto("test", "wrong");
   for(int i=0;i<20;i++) assertEquals(400,c.login(req).getStatusCode().value());
  } finally {System.clearProperty("phonepro.test.unlimited-login");}
 }
}
