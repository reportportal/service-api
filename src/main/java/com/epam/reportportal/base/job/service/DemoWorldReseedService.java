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


package com.epam.reportportal.base.job.service;

import com.epam.reportportal.base.auth.util.AuthUtils;
import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.FeatureFlag;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.util.FeatureFlagHandler;
import java.util.HashMap;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Generates the demo world again after the nightly flush of a demo instance ({@link DemoDataFlushingService}), when
 * {@code rp.environment.variable.demo.reseed-after-flush} is {@code true} (off by default). The flush deletes every
 * organization, project and user except "My organization", so without this a generated world does not survive the
 * night.
 *
 * <p>The world is queued as a job into the default organization, by the administrator the flush keeps, with the
 * pre-checks of {@code POST /v1/demo/world}. A failed submission is logged and does not fail the flush.
 *
 * <p>Not with the single-bucket storage: the flush deletes the whole bucket there after the database reset
 * (EPMRPP-124296), which would also remove the files of a world written right after it. The reseed is skipped with a
 * warning until that is fixed.
 */
@Slf4j
@Service
public class DemoWorldReseedService {

  private final DemoWorldOrgService worldService;
  private final UserRepository userRepository;
  private final FeatureFlagHandler featureFlagHandler;
  private final boolean enabled;

  /**
   * @param worldService       generates the world
   * @param userRepository     finds the administrator
   * @param featureFlagHandler tells the single-bucket storage
   * @param enabled            {@code rp.environment.variable.demo.reseed-after-flush}
   */
  public DemoWorldReseedService(DemoWorldOrgService worldService, UserRepository userRepository,
      FeatureFlagHandler featureFlagHandler,
      @Value("${rp.environment.variable.demo.reseed-after-flush:false}") boolean enabled) {
    this.worldService = worldService;
    this.userRepository = userRepository;
    this.featureFlagHandler = featureFlagHandler;
    this.enabled = enabled;
  }

  /**
   * Queues the world after a flush, when switched on.
   *
   * @return the queued job, or empty when the reseed is off, skipped or could not be queued
   */
  public Optional<DemoJobStatus> reseed() {
    if (!enabled) {
      return Optional.empty();
    }
    if (featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)) {
      log.warn("Demo world reseed skipped: with the single-bucket storage the flush deletes the bucket after the "
          + "database reset (EPMRPP-124296), which would remove the files of the new world");
      return Optional.empty();
    }
    Optional<User> admin = userRepository.findByEmailIgnoreCase(DemoDataFlushingService.SUPERADMIN);
    if (admin.isEmpty()) {
      log.warn("Demo world reseed skipped: the administrator {} does not exist", DemoDataFlushingService.SUPERADMIN);
      return Optional.empty();
    }
    ReportPortalUser principal = principal(admin.get());
    SecurityContext previous = SecurityContextHolder.getContext();
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    SecurityContextHolder.setContext(context);
    try {
      DemoJobStatus job = worldService.generate(null, principal);
      log.info("Demo world reseed queued as job {}", job.id());
      return Optional.of(job);
    } catch (RuntimeException e) {
      log.error("Demo world reseed after the flush could not be queued", e);
      return Optional.empty();
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }

  private static ReportPortalUser principal(User user) {
    UserRole role = user.getRole();
    return ReportPortalUser.userBuilder()
        .withUserName(user.getLogin())
        .withPassword(user.getPassword() == null ? "" : user.getPassword())
        .withAuthorities(AuthUtils.AS_AUTHORITIES.apply(role))
        .withUserId(user.getId())
        .withUserRole(role)
        .withEmail(user.getEmail())
        .withActive(true)
        .withOrganizationDetails(new HashMap<>())
        .build();
  }
}
