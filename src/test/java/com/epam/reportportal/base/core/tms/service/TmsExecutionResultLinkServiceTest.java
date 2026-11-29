package com.epam.reportportal.base.core.tms.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;

class TmsExecutionResultLinkServiceTest {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

  private TmsExecutionResultLinkService service;

  @BeforeEach
  void setUp() {
    service = create(NOW);
  }

  private static TmsExecutionResultLinkService create(Instant now) {
    var s = new TmsExecutionResultLinkService(null, "test-signing-key", Duration.ofHours(24),
        Duration.ofHours(72), Clock.fixed(now, ZoneOffset.UTC));
    s.initialize();
    return s;
  }

  @Test
  void validLink_ShouldVerify() {
    var link = service.createLink("proj", 1, 2, 3, null);

    var payload = service.verify("proj", 1, 2, 3L, link.expiresAtEpochSecond(), link.signature());

    assertEquals(3L, payload.userId());
    assertEquals(NOW.plus(Duration.ofHours(24)).getEpochSecond(), payload.expiresAtEpochSecond());
  }

  @Test
  void requestedTtl_ShouldBeCappedByMax() {
    var link = service.createLink("proj", 1, 2, 3, Duration.ofDays(30));

    assertEquals(NOW.plus(Duration.ofHours(72)).getEpochSecond(), link.expiresAtEpochSecond());
  }

  @Test
  void expiredLink_ShouldBeRejected() {
    var link = service.createLink("proj", 1, 2, 3, Duration.ofMinutes(1));
    var later = create(NOW.plus(Duration.ofMinutes(2)));

    assertThrows(BadCredentialsException.class,
        () -> later.verify("proj", 1, 2, 3L, link.expiresAtEpochSecond(), link.signature()));
  }

  @Test
  void anyChangedField_ShouldBeRejected() {
    var link = service.createLink("proj", 1, 2, 3, null);
    var exp = link.expiresAtEpochSecond();
    var sig = link.signature();

    assertThrows(BadCredentialsException.class, () -> service.verify("other", 1, 2, 3L, exp, sig));
    assertThrows(BadCredentialsException.class, () -> service.verify("proj", 9, 2, 3L, exp, sig));
    assertThrows(BadCredentialsException.class, () -> service.verify("proj", 1, 9, 3L, exp, sig));
    assertThrows(BadCredentialsException.class, () -> service.verify("proj", 1, 2, 9L, exp, sig));
    assertThrows(BadCredentialsException.class,
        () -> service.verify("proj", 1, 2, 3L, exp + 1, sig));
  }

  @Test
  void missingParts_ShouldBeRejected() {
    assertThrows(BadCredentialsException.class,
        () -> service.verify("proj", 1, 2, null, null, null));
  }
}
