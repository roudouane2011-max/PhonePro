package com.phonepro.security;
import com.phonepro.service.LicensingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LicenseEnforcementFilterTest {
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void expiredBlocksValidJwtCaller() throws Exception {
  var service=mock(LicensingService.class);var sid=UUID.randomUUID(); when(service.isLicenceUsable(sid)).thenReturn(false);
  SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(UUID.randomUUID(),sid,"a","OWNER"),null));
  var res=new MockHttpServletResponse();var chain=new MockFilterChain();
  new LicenseEnforcementFilter(service).doFilter(new MockHttpServletRequest("GET","/api/v1/sales"),res,chain);
  assertEquals(403,res.getStatus());assertNull(chain.getRequest());
 }
 @Test void usableLicensePasses() throws Exception {
  var service=mock(LicensingService.class);var sid=UUID.randomUUID();when(service.isLicenceUsable(sid)).thenReturn(true);
  SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(UUID.randomUUID(),sid,"a","OWNER"),null));
  var res=new MockHttpServletResponse();var chain=new MockFilterChain();
  new LicenseEnforcementFilter(service).doFilter(new MockHttpServletRequest("GET","/api/v1/sales"),res,chain);
  assertEquals(200,res.getStatus());assertNotNull(chain.getRequest());
 }
 @Test void anonymousAndAuthEndpointsContinueToSecurityChain() throws Exception {
  var service=mock(LicensingService.class);var filter=new LicenseEnforcementFilter(service);var chain=new MockFilterChain();
  filter.doFilter(new MockHttpServletRequest("GET","/api/v1/sales"),new MockHttpServletResponse(),chain);assertNotNull(chain.getRequest());verifyNoInteractions(service);
  var authChain=new MockFilterChain();filter.doFilter(new MockHttpServletRequest("POST","/api/v1/auth/activate-key"),new MockHttpServletResponse(),authChain);assertNotNull(authChain.getRequest());
 }
 @Test void licenseErrorFailsClosed() throws Exception {
  var service=mock(LicensingService.class);var sid=UUID.randomUUID();when(service.isLicenceUsable(sid)).thenThrow(new IllegalStateException());
  SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(UUID.randomUUID(),sid,"a","OWNER"),null));
  var res=new MockHttpServletResponse();var chain=new MockFilterChain();new LicenseEnforcementFilter(service).doFilter(new MockHttpServletRequest("GET","/api/v1/sales"),res,chain);
  assertEquals(503,res.getStatus());assertNull(chain.getRequest());
 }
}
