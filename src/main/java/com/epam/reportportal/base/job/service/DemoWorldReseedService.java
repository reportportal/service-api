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
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.FeatureFlag;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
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
 * <p>The world is queued as a job by the administrator the flush keeps, with the pre-checks of
 * {@code POST /v1/demo/world}, into the first organization found of:
 * <ol>
 *   <li>the one whose slug is set in {@code rp.environment.variable.demo.reseed-organization}; when it is set and
 *   there is no such organization, the reseed is skipped (a wrong setting must not move the demo data elsewhere);</li>
 *   <li>the personal organization of {@value DemoDataFlushingService#DEFAULT_USER}, the user people sign in with on
 *   the demo instance (personal organizations come with the organizations plugin);</li>
 *   <li>the default organization {@value DemoWorldOrgService#DEFAULT_ORGANIZATION_SLUG}.</li>
 * </ol>
 * None found: the reseed is skipped with a warning. A failed submission is logged and does not fail the flush.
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
  private final OrganizationRepositoryCustom organizations;
  private final OrganizationRepository organizationRepository;
  private final FeatureFlagHandler featureFlagHandler;
  private final boolean enabled;
  private final String organizationSlug;

  /**
   * @param worldService           generates the world
   * @param userRepository         finds the administrator and the default user
   * @param organizations          finds an organization by its slug
   * @param organizationRepository finds the personal organization of the default user
   * @param featureFlagHandler     tells the single-bucket storage
   * @param enabled                {@code rp.environment.variable.demo.reseed-after-flush}
   * @param organizationSlug       {@code rp.environment.variable.demo.reseed-organization}: the slug of the target
   *                               organization; empty for the personal organization of the default user, else the
   *                               default organization
   */
  public DemoWorldReseedService(DemoWorldOrgService worldService, UserRepository userRepository,
      OrganizationRepositoryCustom organizations, OrganizationRepository organizationRepository,
      FeatureFlagHandler featureFlagHandler,
      @Value("${rp.environment.variable.demo.reseed-after-flush:false}") boolean enabled,
      @Value("${rp.environment.variable.demo.reseed-organization:}") String organizationSlug) {
    this.worldService = worldService;
    this.userRepository = userRepository;
    this.organizations = organizations;
    this.organizationRepository = organizationRepository;
    this.featureFlagHandler = featureFlagHandler;
    this.enabled = enabled;
    this.organizationSlug = organizationSlug == null ? "" : organizationSlug.trim();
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
    Optional<Organization> target = targetOrganization();
    if (target.isEmpty()) {
      return Optional.empty();
    }
    ReportPortalUser principal = principal(admin.get());
    SecurityContext previous = SecurityContextHolder.getContext();
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    SecurityContextHolder.setContext(context);
    try {
      DemoJobStatus job = worldService.generate(target.get().getId(), principal);
      log.info("Demo world reseed queued as job {} in organization '{}'", job.id(), target.get().getSlug());
      return Optional.of(job);
    } catch (RuntimeException e) {
      log.error("Demo world reseed after the flush could not be queued", e);
      return Optional.empty();
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }

  /**
   * The organization the world goes into; empty, with a warning, when none is found.
   */
  Optional<Organization> targetOrganization() {
    if (!organizationSlug.isEmpty()) {
      Optional<Organization> configured = organizations.findOrganizationBySlug(organizationSlug);
      if (configured.isEmpty()) {
        log.warn("Demo world reseed skipped: the organization '{}' set in "
            + "rp.environment.variable.demo.reseed-organization does not exist", organizationSlug);
      }
      return configured;
    }
    Optional<Organization> personal = userRepository.findByEmailIgnoreCase(DemoDataFlushingService.DEFAULT_USER)
        .flatMap(user -> organizationRepository.findByOwnerIdAndOrganizationType(user.getId(),
            OrganizationType.PERSONAL));
    if (personal.isPresent()) {
      return personal;
    }
    Optional<Organization> fallback = organizations.findOrganizationBySlug(
            DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG)
        .filter(org -> org.getOrganizationType() != OrganizationType.PERSONAL);
    if (fallback.isEmpty()) {
      log.warn("Demo world reseed skipped: no organization found (no reseed-organization setting, no personal "
          + "organization of {}, no organization '{}')", DemoDataFlushingService.DEFAULT_USER,
          DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG);
    }
    return fallback;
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
