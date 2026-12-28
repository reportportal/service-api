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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.FeatureFlag;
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

  @Mock
  private DemoWorldOrgService worldService;

  @Mock
  private UserRepository userRepository;

  @Mock
  private FeatureFlagHandler featureFlagHandler;

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void offByDefaultDoesNothing() {
    assertThat(service(false).reseed()).isEmpty();
    verifyNoInteractions(worldService, userRepository, featureFlagHandler);
  }

  @Test
  void queuesTheWorldAsTheAdministratorInTheDefaultOrganization() {
    when(featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)).thenReturn(false);
    when(userRepository.findByEmailIgnoreCase(DemoDataFlushingService.SUPERADMIN)).thenReturn(Optional.of(admin()));
    AtomicReference<Authentication> during = new AtomicReference<>();
    DemoJobStatus job = job();
    when(worldService.generate(isNull(), any())).thenAnswer(call -> {
      during.set(SecurityContextHolder.getContext().getAuthentication());
      return job;
    });

    assertThat(service(true).reseed()).contains(job);

    ReportPortalUser principal = (ReportPortalUser) during.get().getPrincipal();
    assertThat(principal.getUserId()).isEqualTo(1L);
    assertThat(principal.getUserRole()).isEqualTo(UserRole.ADMINISTRATOR);
    verify(worldService).generate(isNull(), any(ReportPortalUser.class));
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void skippedWithTheSingleBucketStorage() {
    when(featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)).thenReturn(true);
    assertThat(service(true).reseed()).isEmpty();
    verifyNoInteractions(worldService);
  }

  @Test
  void aRefusedWorldDoesNotFailTheFlush() {
    when(featureFlagHandler.isEnabled(FeatureFlag.SINGLE_BUCKET)).thenReturn(false);
    when(userRepository.findByEmailIgnoreCase(DemoDataFlushingService.SUPERADMIN)).thenReturn(Optional.of(admin()));
    when(worldService.generate(isNull(), any())).thenThrow(new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT,
        "The demo world is already in the instance."));
    assertThat(service(true).reseed()).isEmpty();
  }

  private DemoWorldReseedService service(boolean enabled) {
    return new DemoWorldReseedService(worldService, userRepository, featureFlagHandler, enabled);
  }

  private static User admin() {
    User user = new User();
    user.setId(1L);
    user.setLogin(DemoDataFlushingService.SUPERADMIN);
    user.setEmail(DemoDataFlushingService.SUPERADMIN);
    user.setRole(UserRole.ADMINISTRATOR);
    return user;
  }

  private static DemoJobStatus job() {
    return new DemoJobStatus(UUID.randomUUID(), "world", null, DemoJobStatus.State.QUEUED, null, List.of(), 0, 0,
        Map.of(), List.of(), null, Instant.now(), null);
  }
}
