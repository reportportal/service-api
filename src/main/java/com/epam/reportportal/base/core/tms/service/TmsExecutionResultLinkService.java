/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.infrastructure.persistence.dao.ServerSettingsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ServerSettings;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Creates and verifies stateless HMAC-signed links that let an external system (e.g. a device cloud) write the result of
 * a single TMS manual test case execution without holding a user token.
 *
 * <p>A link is bound to the project, launch, execution and the issuing user. Nothing is stored: the link stops working
 * when it expires, when the issuer is disabled or loses edit access (checked by the caller on every use), or when the
 * master secret is rotated.
 */
@Component
public class TmsExecutionResultLinkService {

  private static final String CANONICAL_VERSION = "v1";
  private static final String HMAC_ALGORITHM = "HmacSHA256";
  private static final String SECRET_KEY = "secret.key";
  private static final String KEY_CONTEXT = "rp-tms-execution-result-v1";

  private final ServerSettingsRepository serverSettingsRepository;
  private final String signingKey;
  private final Duration defaultTtl;
  private final Duration maxTtl;
  private final Clock clock;

  private byte[] derivedKey;

  /**
   * Creates the link service.
   *
   * @param serverSettingsRepository server settings repository
   * @param signingKey               configured signing key
   * @param defaultTtl               lifetime used when the caller does not ask for one
   * @param maxTtl                   upper bound for a requested lifetime
   */
  @Autowired
  public TmsExecutionResultLinkService(ServerSettingsRepository serverSettingsRepository,
      @Value("${rp.jwt.signing-key:}") String signingKey,
      @Value("${rp.tms.execution-link.ttl:PT24H}") Duration defaultTtl,
      @Value("${rp.tms.execution-link.max-ttl:PT72H}") Duration maxTtl) {
    this(serverSettingsRepository, signingKey, defaultTtl, maxTtl, Clock.systemUTC());
  }

  public TmsExecutionResultLinkService(ServerSettingsRepository serverSettingsRepository,
      String signingKey, Duration defaultTtl, Duration maxTtl, Clock clock) {
    this.serverSettingsRepository = serverSettingsRepository;
    this.signingKey = signingKey;
    this.defaultTtl = defaultTtl;
    this.maxTtl = maxTtl;
    this.clock = clock;
  }

  /**
   * Derives a feature-specific key from the shared master secret.
   */
  @PostConstruct
  void initialize() {
    derivedKey = hmac(resolveMasterSecret().getBytes(StandardCharsets.UTF_8), KEY_CONTEXT);
  }

  /**
   * Signs a link for one execution.
   *
   * @param projectKey  project key
   * @param launchId    launch ID
   * @param executionId test case execution ID
   * @param userId      issuing user ID
   * @param ttl         requested lifetime, {@code null} for the default; capped by the configured maximum
   * @return signature and expiration time
   */
  public SignedLink createLink(String projectKey, long launchId, long executionId, long userId,
      Duration ttl) {
    var effectiveTtl = ttl == null ? defaultTtl : ttl;
    if (effectiveTtl.isNegative() || effectiveTtl.isZero()) {
      effectiveTtl = defaultTtl;
    }
    if (effectiveTtl.compareTo(maxTtl) > 0) {
      effectiveTtl = maxTtl;
    }
    long expiresAt = Instant.now(clock).plus(effectiveTtl).getEpochSecond();
    return new SignedLink(sign(projectKey, launchId, executionId, userId, expiresAt), expiresAt);
  }

  /**
   * Verifies a link.
   *
   * @return verified payload
   * @throws BadCredentialsException when any part is missing, invalid or expired
   */
  public LinkPayload verify(String projectKey, long launchId, long executionId, Long userId,
      Long exp, String signature) {
    if (!StringUtils.hasText(projectKey) || userId == null || exp == null
        || !StringUtils.hasText(signature) || exp <= Instant.now(clock).getEpochSecond()) {
      throw invalidLink();
    }
    var expected = sign(projectKey, launchId, executionId, userId, exp);
    if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
        signature.getBytes(StandardCharsets.US_ASCII))) {
      throw invalidLink();
    }
    return new LinkPayload(projectKey, launchId, executionId, userId, exp);
  }

  private String resolveMasterSecret() {
    if (StringUtils.hasText(signingKey)) {
      return signingKey;
    }
    return serverSettingsRepository.findByKey(SECRET_KEY).map(ServerSettings::getValue)
        .orElseGet(serverSettingsRepository::generateSecret);
  }

  private String sign(String projectKey, long launchId, long executionId, long userId,
      long expiresAt) {
    var canonical = String.join("\n", CANONICAL_VERSION, projectKey, Long.toString(launchId),
        Long.toString(executionId), Long.toString(userId), Long.toString(expiresAt));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(derivedKey, canonical));
  }

  private byte[] hmac(byte[] key, String value) {
    try {
      var mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
      return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException | InvalidKeyException exception) {
      throw new IllegalStateException("Unable to create execution result link signature",
          exception);
    }
  }

  private BadCredentialsException invalidLink() {
    return new BadCredentialsException("Invalid or expired execution result link");
  }

  /**
   * Result of signing a link.
   *
   * @param signature            URL-safe signature
   * @param expiresAtEpochSecond expiration epoch seconds
   */
  public record SignedLink(String signature, long expiresAtEpochSecond) {

  }

  /**
   * Verified link fields.
   */
  public record LinkPayload(String projectKey, long launchId, long executionId, long userId,
                            long expiresAtEpochSecond) {

  }
}
