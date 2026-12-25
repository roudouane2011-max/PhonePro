package com.phonepro.prototype;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HandshakeSecurityTest {
    private final Instant now = Instant.parse("2026-11-11T12:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final KeyPair keys;
    HandshakeSecurityTest() throws Exception {var gen=KeyPairGenerator.getInstance("RSA"); gen.initialize(2048); keys=gen.generateKeyPair();}
    private HandshakeVerifier.Response response(String plan,String account,String expiry,boolean disabled,String issued,String until,String signature){
        return new HandshakeVerifier.Response("PHONE_PRO","inst-test",plan,account,expiry,disabled,"",List.of("POS"),issued,until,"nonce","SHA256withRSA",signature);
    }
    private HandshakeVerifier.Response sign(HandshakeVerifier.Response r) throws Exception {
        var s=Signature.getInstance("SHA256withRSA");s.initSign(keys.getPrivate());
        s.update(HandshakeVerifier.canonical(r,"device-test").getBytes(StandardCharsets.UTF_8));
        return response(r.licenseStatus(),r.accountStatus(),r.expiryDate(),r.remoteDisabled(),r.issuedAt(),r.validUntil(),Base64.getEncoder().encodeToString(s.sign()));
    }
    private HandshakeVerifier.Response trial() throws Exception {return sign(response("TRIAL","PENDING","2026-11-12T12:00:00Z",false,"2026-11-11T10:00:00Z","2026-12-12T12:00:00Z",""));}
    @Test void validSignatureAndBindings() throws Exception {
        var verifier=new HandshakeVerifier(keys.getPublic(),clock);var r=trial();
        assertTrue(verifier.verify(r,"PHONE_PRO","inst-test","device-test"));
        assertFalse(verifier.verify(r,"PHONE_PRO","inst-test","other-device"));
        assertFalse(verifier.verify(r,"PHONE_PRO","other-installation","device-test"));
        assertFalse(verifier.verify(r,"OTHER_PRODUCT","inst-test","device-test"));
    }
    @Test void tamperedStatusRejected() throws Exception {
        var r=trial();var tampered=response("TRIAL","PENDING",r.expiryDate(),true,r.issuedAt(),r.validUntil(),r.signature());
        assertFalse(new HandshakeVerifier(keys.getPublic(),clock).verify(tampered,"PHONE_PRO","inst-test","device-test"));
    }
    @Test void oldSignedResponseNeverExceedsFourteenDays() throws Exception {
        var r=trial();var later=Clock.fixed(now.plus(Duration.ofDays(15)),ZoneOffset.UTC);
        assertFalse(new HandshakeVerifier(keys.getPublic(),later).verify(r,"PHONE_PRO","inst-test","device-test"));
    }
    @Test void signedPermissionRequiresStatusAndUnexpiredLicense() throws Exception {
        var policy=new HandshakeAuthorizationPolicy(new HandshakeVerifier(keys.getPublic(),clock),clock);
        assertTrue(policy.permits(trial(),"PHONE_PRO","inst-test","device-test"));
        for(var r:List.of(response("TRIAL","BLOCKED","2026-11-12T12:00:00Z",false,"2026-11-11T10:00:00Z","2026-12-12T12:00:00Z",""),
            response("TRIAL","PENDING","2026-11-10T12:00:00Z",false,"2026-11-11T10:00:00Z","2026-12-12T12:00:00Z",""),
            response("TRIAL","PENDING","2026-11-12T12:00:00Z",true,"2026-11-11T10:00:00Z","2026-12-12T12:00:00Z",""),
            response("UNKNOWN","ACTIVE","2026-11-12T12:00:00Z",false,"2026-11-11T10:00:00Z","2026-12-12T12:00:00Z","")))
            assertFalse(policy.permits(sign(r),"PHONE_PRO","inst-test","device-test"));
    }
}
