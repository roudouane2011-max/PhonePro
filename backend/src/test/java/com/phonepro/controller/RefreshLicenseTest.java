package com.phonepro.controller;
import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.LicenseStatusDto;
import com.phonepro.security.JwtService;
import com.phonepro.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefreshLicenseTest {
 @Test void invalidLicenseCannotRefresh() {
  UUID id=UUID.randomUUID(), sid=UUID.randomUUID();
  var users=mock(UserRepository.class); var jwt=mock(JwtService.class); var lic=mock(LicensingService.class);
  var user=User.builder().id(id).store(Store.builder().id(sid).build()).active(true).build();
  when(users.findById(id)).thenReturn(Optional.of(user));
  when(jwt.parse(anyString())).thenReturn(new JwtService.TokenData(id,sid,"user","OWNER",JwtService.TYPE_REFRESH,Instant.now().plusSeconds(60)));
  when(lic.getLicenseStatus(sid)).thenReturn(LicenseStatusDto.builder().registered(true).expired(true).status("EXPIRED").build());
  var controller=new AuthController(lic,mock(EmailVerificationService.class),users,mock(StoreRepository.class),mock(PasswordEncoder.class),jwt,mock(ProvisioningService.class));
  assertEquals(403,controller.refresh(Map.of("refreshToken","test")).getStatusCode().value());
  verify(jwt,never()).issueAccess(any());
 }
 @Test void wrongStoreCannotRefresh() {
  UUID id=UUID.randomUUID(), sid=UUID.randomUUID();
  var users=mock(UserRepository.class); var jwt=mock(JwtService.class); var lic=mock(LicensingService.class);
  when(users.findById(id)).thenReturn(Optional.of(User.builder().id(id).store(Store.builder().id(sid).build()).active(true).build()));
  when(jwt.parse(anyString())).thenReturn(new JwtService.TokenData(id,UUID.randomUUID(),"user","OWNER",JwtService.TYPE_REFRESH,Instant.now().plusSeconds(60)));
  var controller=new AuthController(lic,mock(EmailVerificationService.class),users,mock(StoreRepository.class),mock(PasswordEncoder.class),jwt,mock(ProvisioningService.class));
  assertEquals(401,controller.refresh(Map.of("refreshToken","test")).getStatusCode().value());
  verify(jwt,never()).issueAccess(any());
 }
}
