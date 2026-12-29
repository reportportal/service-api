/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.auth;

import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Component
public class OAuthHelper {

  private String defaultToken;

  private String superadminToken;

  private String customerToken;

  @Value("${rp.oauth2.providers.internal.issuer-uri}")
  private String issuerUri;

  @Value("${rp.oauth2.providers.internal.secret-key}")
  private String signingKey;

  public String getDefaultToken() {
    return defaultToken == null ?
        defaultToken = createAccessToken("default@reportportal.internal", "1q2w3e", UserRole.USER) :
        defaultToken;
  }

  public String getSuperadminToken() {
    return superadminToken == null ?
        superadminToken = createAccessToken("admin@reportportal.internal", "erebus", UserRole.ADMINISTRATOR) :
        superadminToken;
  }

  public String getCustomerToken() {
    return customerToken == null ?
        customerToken = createAccessToken("default@reportportal.internal", "erebus", UserRole.USER) :
        customerToken;
  }

  public String createAccessToken(String username, String password, UserRole... roles) {
    var authorities = Arrays.stream(roles)
        .map(role -> "ROLE_" + role)
        .toList();
    var issuedAt = Instant.now();
    var claims = JwtClaimsSet.builder()
        .subject(username)
        .issuer(issuerUri)
        .audience(List.of("reportportal"))
        .claim("user_name", username)
        .claim("scope", "ui")
        .claim("authorities", authorities)
        .issuedAt(issuedAt)
        .expiresAt(issuedAt.plus(1, ChronoUnit.DAYS))
        .build();
    var header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();

    return getJwtEncoder().encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  private NimbusJwtEncoder getJwtEncoder() {
    var secretKey = new SecretKeySpec(signingKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey));
  }
}
