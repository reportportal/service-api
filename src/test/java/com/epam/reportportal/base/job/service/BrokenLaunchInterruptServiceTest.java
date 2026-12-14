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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.events.domain.LaunchFinishedEvent;
import com.epam.reportportal.base.core.launch.changes.LaunchChangesHandler;
import com.epam.reportportal.base.core.launch.util.InstanceBaseUrlStore;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class BrokenLaunchInterruptServiceTest {

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Mock
  private LaunchRepository launchRepository;

  @Mock
  private TestItemRepository testItemRepository;

  @Mock
  private LogRepository logRepository;

  @Mock
  private TestItemStatisticsService statisticsService;

  @Mock
  private LaunchChangesHandler launchChangesHandler;

  @Mock
  private OrganizationRepository organizationRepository;

  @Mock
  private InstanceBaseUrlStore instanceBaseUrlStore;

  @InjectMocks
  private BrokenLaunchInterruptService brokenLaunchInterruptService;

  @Test
  void interruptsLaunchWithoutInProgressItems() {
    long launchId = 1L;
    Launch launch = launch(launchId, StatusEnum.IN_PROGRESS);

    when(launchRepository.findById(launchId)).thenReturn(Optional.of(launch));
    when(testItemRepository.hasItemsInStatusByLaunch(launchId, StatusEnum.IN_PROGRESS)).thenReturn(
        false);

    brokenLaunchInterruptService.interruptIfStillBroken(launchId, 2L, Duration.ofDays(1));

    assertEquals(StatusEnum.INTERRUPTED, launch.getStatus());
    verify(statisticsService).acquireAdvisoryLock(launchId);
    verify(launchRepository).save(launch);
    verify(eventPublisher).publishEvent(any());
  }

  @Test
  void finishEventCarriesRememberedBaseUrlAndOrgSlug() {
    long launchId = 1L;
    long orgId = 2L;
    Launch launch = launch(launchId, StatusEnum.IN_PROGRESS);
    Organization organization = new Organization();
    organization.setSlug("my-org");

    when(launchRepository.findById(launchId)).thenReturn(Optional.of(launch));
    when(testItemRepository.hasItemsInStatusByLaunch(launchId, StatusEnum.IN_PROGRESS)).thenReturn(
        false);
    when(instanceBaseUrlStore.find()).thenReturn(Optional.of("http://rp.example.com"));
    when(organizationRepository.findById(orgId)).thenReturn(Optional.of(organization));

    brokenLaunchInterruptService.interruptIfStillBroken(launchId, orgId, Duration.ofDays(1));

    ArgumentCaptor<LaunchFinishedEvent> captor = ArgumentCaptor.forClass(LaunchFinishedEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    LaunchFinishedEvent event = captor.getValue();
    assertEquals("http://rp.example.com", event.getBaseUrl());
    assertEquals("my-org", event.getOrgSlug());
    assertEquals(orgId, event.getOrganizationId());
    assertEquals(launchId, event.getId());
  }

  @Test
  void finishEventHasNoBaseUrlWhenNoneRemembered() {
    long launchId = 1L;
    Launch launch = launch(launchId, StatusEnum.IN_PROGRESS);

    when(launchRepository.findById(launchId)).thenReturn(Optional.of(launch));
    when(testItemRepository.hasItemsInStatusByLaunch(launchId, StatusEnum.IN_PROGRESS)).thenReturn(
        false);
    when(instanceBaseUrlStore.find()).thenReturn(Optional.empty());
    when(organizationRepository.findById(2L)).thenReturn(Optional.empty());

    brokenLaunchInterruptService.interruptIfStillBroken(launchId, 2L, Duration.ofDays(1));

    ArgumentCaptor<LaunchFinishedEvent> captor = ArgumentCaptor.forClass(LaunchFinishedEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    assertNull(captor.getValue().getBaseUrl());
    assertNull(captor.getValue().getOrgSlug());
  }

  @Test
  void skipsLaunchThatIsNoLongerInProgress() {
    long launchId = 1L;
    Launch launch = launch(launchId, StatusEnum.PASSED);

    when(launchRepository.findById(launchId)).thenReturn(Optional.of(launch));

    brokenLaunchInterruptService.interruptIfStillBroken(launchId, 2L, Duration.ofDays(1));

    verify(launchRepository, never()).save(any());
    verify(testItemRepository, never()).interruptInProgressItems(any());
  }

  @Test
  void interruptsItemsAndLaunchWhenInProgressItemsAndLogsAreStale() {
    long launchId = 1L;
    Duration maxDuration = Duration.ofDays(1);
    Launch launch = launch(launchId, StatusEnum.IN_PROGRESS);

    when(launchRepository.findById(launchId)).thenReturn(Optional.of(launch));
    when(testItemRepository.hasItemsInStatusByLaunch(launchId, StatusEnum.IN_PROGRESS)).thenReturn(
        true);
    when(testItemRepository.hasItemsInStatusAddedLately(launchId, maxDuration,
        StatusEnum.IN_PROGRESS)).thenReturn(false);
    when(testItemRepository.hasLogs(launchId, maxDuration, StatusEnum.IN_PROGRESS)).thenReturn(
        true);
    when(
        logRepository.hasLogsAddedLately(maxDuration, launchId, StatusEnum.IN_PROGRESS)).thenReturn(
        false);

    brokenLaunchInterruptService.interruptIfStillBroken(launchId, 2L, maxDuration);

    verify(statisticsService).acquireAdvisoryLock(launchId);
    verify(testItemRepository).interruptInProgressItems(launchId);
    verify(statisticsService).addInterruptionStatistics(launchId);
    assertEquals(StatusEnum.INTERRUPTED, launch.getStatus());
  }

  @Test
  void interruptIfStillBrokenRunsInNewTransaction() throws NoSuchMethodException {
    Method method = BrokenLaunchInterruptService.class.getMethod("interruptIfStillBroken",
        Long.class, Long.class, Duration.class);

    Transactional transactional = method.getAnnotation(Transactional.class);

    assertNotNull(transactional);
    assertEquals(Propagation.REQUIRES_NEW, transactional.propagation());
  }

  private Launch launch(Long launchId, StatusEnum status) {
    Launch launch = new Launch();
    launch.setId(launchId);
    launch.setStatus(status);
    return launch;
  }
}
