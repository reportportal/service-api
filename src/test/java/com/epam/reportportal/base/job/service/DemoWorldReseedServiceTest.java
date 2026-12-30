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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class DemoWorldReseedServiceTest {

  private static final long DEFAULT_ORG = 1L;
  private static final long PERSONAL_ORG = 7L;
  private static final long CONFIGURED_ORG = 9L;
  private static final long DEFAULT_USER_ID = 2L;

  @Mock
  private DemoWorldOrgService worldService;

  @Mock
  private UserRepository userRepository;

  @Mock
  private OrganizationRepositoryCustom organizations;

  @Mock
  private OrganizationRepository organizationRepository;

  @Mock
  private FeatureFlagHandler featureFlagHandler;

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void offByDefaultDoesNothing() {
    assertThat(service(false, "").reseed()).isEmpty();
    verifyNoInteractions(worldService, userRepository, organizations, organizationRepository, featureFlagHandler);
  }

  @Test
  void queuesTheWorldAsTheAdministratorInTheDefaultOrganization() {
    switchedOnWithAdmin();
    noPersonalOrganization();
    when(organizations.findOrganizationBySlug(DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG))
        .thenReturn(Optional.of(org(DEFAULT_ORG, DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG,
            OrganizationType.INTERNAL)));
    AtomicReference<Authentication> during = new AtomicReference<>();
    DemoJobStatus job = job();
    when(worldService.generate(eq(DEFAULT_ORG), any())).thenAnswer(call -> {
      during.set(SecurityContextHolder.getContext().getAuthentication());
      return job;
    });

    assertThat(service(true, "").reseed()).contains(job);

    ReportPortalUser principal = (ReportPortalUser) during.get().getPrincipal();
    assertThat(principal.getUserId()).isEqualTo(1L);
    assertThat(principal.getUserRole()).isEqualTo(UserRole.ADMINISTRATOR);
    verify(worldService).generate(eq(DEFAULT_ORG), any(ReportPortalUser.class));
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void prefersThePersonalOrganizationOfTheDefaultUser() {
    switchedOnWithAdmin();
    when(userRepository.findByEmailIgnoreCase(DemoDataFlushingService.DEFAULT_USER))
        .thenReturn(Optional.of(user(DEFAULT_USER_ID, DemoDataFlushingService.DEFAULT_USER, UserRole.USER)));
    when(organizationRepository.findByOwnerIdAndOrganizationType(DEFAULT_USER_ID, OrganizationType.PERSONAL))
        .thenReturn(Optional.of(org(PERSONAL_ORG, "default-personal", OrganizationType.PERSONAL)));
    DemoJobStatus job = job();
    when(worldService.generate(eq(PERSONAL_ORG), any())).thenReturn(job);

    assertThat(service(true, "").reseed()).contains(job);

    verify(worldService).generate(eq(PERSONAL_ORG), any(ReportPortalUser.class));
    verifyNoInteractions(organizations);
  }

  @Test
  void theConfiguredOrganizationComesFirst() {
    switchedOnWithAdmin();
    when(organizations.findOrganizationBySlug("reportportal-demo"))
        .thenReturn(Optional.of(org(CONFIGURED_ORG, "reportportal-demo", OrganizationType.INTERNAL)));
    DemoJobStatus job = job();
    when(worldService.generate(eq(CONFIGURED_ORG), any())).thenReturn(job);

    assertThat(service(true, " reportportal-demo ").reseed()).contains(job);

    verify(worldService).generate(eq(CONFIGURED_ORG), any(ReportPortalUser.class));
    verifyNoInteractions(organizationRepository);
  }

  @Test
  void aConfiguredOrganizationThatDoesNotExistSkipsTheReseed() {
    switchedOnWithAdmin();
    when(organizations.findOrganizationBySlug("renamed")).thenReturn(Optional.empty());

    assertThat(service(true, "renamed").reseed()).isEmpty();

    verifyNoInteractions(worldService, organizationRepository);
  }

  @Test
  void noOrganizationFoundSkipsTheReseed() {
    switchedOnWithAdmin();
    noPersonalOrganization();
    when(organizations.findOrganizationBySlug(DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG))
        .thenReturn(Optional.empty());

    assertThat(service(true, "").reseed()).isEmpty();

    verifyNoInteractions(worldService);
  }

  @Test
  void skippedWithTheSingleBucketStorage() {
    when(featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)).thenReturn(true);
    assertThat(service(true, "").reseed()).isEmpty();
    verifyNoInteractions(worldService);
  }

  @Test
  void aRefusedWorldDoesNotFailTheFlush() {
    switchedOnWithAdmin();
    noPersonalOrganization();
    when(organizations.findOrganizationBySlug(DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG))
        .thenReturn(Optional.of(org(DEFAULT_ORG, DemoWorldOrgService.DEFAULT_ORGANIZATION_SLUG,
            OrganizationType.INTERNAL)));
    when(worldService.generate(eq(DEFAULT_ORG), any())).thenThrow(new ReportPortalException(
        ErrorType.DEMO_DATA_CONFLICT, "The organization already has a project 'Demo Quality Hub'. Delete it to "
        + "generate the demo data."));
    assertThat(service(true, "").reseed()).isEmpty();
  }

  private void switchedOnWithAdmin() {
    when(featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)).thenReturn(false);
    when(userRepository.findByEmailIgnoreCase(DemoDataFlushingService.SUPERADMIN))
        .thenReturn(Optional.of(user(1L, DemoDataFlushingService.SUPERADMIN, UserRole.ADMINISTRATOR)));
  }

  private void noPersonalOrganization() {
    when(userRepository.findByEmailIgnoreCase(DemoDataFlushingService.DEFAULT_USER))
        .thenReturn(Optional.of(user(DEFAULT_USER_ID, DemoDataFlushingService.DEFAULT_USER, UserRole.USER)));
    when(organizationRepository.findByOwnerIdAndOrganizationType(DEFAULT_USER_ID, OrganizationType.PERSONAL))
        .thenReturn(Optional.empty());
  }

  private DemoWorldReseedService service(boolean enabled, String organizationSlug) {
    return new DemoWorldReseedService(worldService, userRepository, organizations, organizationRepository,
        featureFlagHandler, enabled, organizationSlug);
  }

  private static User user(long id, String email, UserRole role) {
    User user = new User();
    user.setId(id);
    user.setLogin(email);
    user.setEmail(email);
    user.setRole(role);
    return user;
  }

  private static Organization org(long id, String slug, OrganizationType type) {
    Organization org = new Organization();
    org.setId(id);
    org.setSlug(slug);
    org.setOrganizationType(type);
    return org;
  }

  private static DemoJobStatus job() {
    return new DemoJobStatus(UUID.randomUUID(), "world", null, DemoJobStatus.State.QUEUED, null, List.of(), 0, 0,
        Map.of(), List.of(), null, Instant.now(), null);
  }
}
