/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.core.auth.impl;

import com.epam.reportportal.base.core.auth.TokenBlacklistService;
import com.epam.reportportal.base.core.integration.grafana.GrafanaSessionService;
import com.epam.reportportal.base.infrastructure.persistence.dao.RevokedTokenRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.RevokedToken;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * JPA-backed implementation of {@link TokenBlacklistService}.
 *
 * <p>Per-token rows expire alongside their underlying JWT; per-user rows expire after the
 * configured access-token validity (no JWT issued before {@code revokedAt} can outlive that window).
 */
@Service
@RequiredArgsConstructor
public class TokenBlacklistServiceImpl implements TokenBlacklistService {

  private final RevokedTokenRepository revokedTokenRepository;
  private final GrafanaSessionService grafanaSessionService;

  @Override
  @Transactional
  public void revoke(String jti) {
    if (StringUtils.isBlank(jti)) {
      throw new IllegalArgumentException("jti must not be blank");
    }
    revokedTokenRepository.save(RevokedToken.forJti(jti));
  }

  @Override
  @Transactional
  public void revokeSubject(String subject) {
    if (StringUtils.isBlank(subject)) {
      throw new IllegalArgumentException("subject must not be blank");
    }
    revokedTokenRepository.save(RevokedToken.forSubject(subject));
  }

  @Override
  @Transactional
  public void revokeUserTokens(User user) {
    revokeSubject(user.getLogin());
    if (StringUtils.isNotBlank(user.getExternalId())) {
      revokeSubject(user.getExternalId());
    }
    grafanaSessionService.revokeForSubject(user.getLogin());
  }

  /**
   * {@inheritDoc}
   *
   * <p>Runs on every JWT request. It is one SELECT, so it has no transaction of its own: that would only add a COMMIT
   * round trip. The answer always comes from the database.
   */
  @Override
  public boolean isRevoked(String jti, String subject, Instant issuedAt) {
    return revokedTokenRepository.isRevoked(jti, subject, issuedAt);
  }
}
