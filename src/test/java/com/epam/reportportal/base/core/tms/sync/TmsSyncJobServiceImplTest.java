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

package com.epam.reportportal.base.core.tms.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.enums.TmsSyncProvider;
import com.epam.reportportal.base.core.tms.enums.TmsSyncStatus;
import com.epam.reportportal.base.core.tms.sync.dto.FetchTestCasesResult;
import com.epam.reportportal.base.core.tms.sync.dto.RemoteFolder;
import com.epam.reportportal.base.core.tms.sync.dto.RemoteTestCase;
import com.epam.reportportal.base.core.tms.sync.mapper.TmsSyncJobMapper;
import com.epam.reportportal.base.core.tms.sync.service.TmsFolderSyncService;
import com.epam.reportportal.base.core.tms.sync.service.TmsTestCaseSyncService;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsSyncJobRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestFolderRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsSyncJob;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.sync.SyncScopeConfig;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class TmsSyncJobServiceImplTest {

  private static final long PROJECT_ID = 1L;
  private static final long INTEGRATION_ID = 2L;
  private static final long JOB_ID = 10L;
  private static final long LOCAL_FOLDER_ID = 77L;

  @Mock
  private TmsSyncJobRepository tmsSyncJobRepository;
  @Mock
  private IntegrationRepository integrationRepository;
  @Mock
  private TmsTestFolderRepository tmsTestFolderRepository;
  @Mock
  private TmsSyncJobMapper tmsSyncJobMapper;
  @Mock
  private TmsFolderSyncService tmsFolderSyncService;
  @Mock
  private TmsTestCaseSyncService tmsTestCaseSyncService;
  @Mock
  private PlatformTransactionManager transactionManager;
  @Mock
  private ApplicationEventPublisher eventPublisher;
  @Mock
  private TmsSyncConnector<Integration> connector;
  @Captor
  private ArgumentCaptor<List<RemoteTestCase>> batchCaptor;

  private TmsSyncJobServiceImpl sut;

  @BeforeEach
  void setUp() {
    sut = new TmsSyncJobServiceImpl(tmsSyncJobRepository, integrationRepository,
        tmsTestFolderRepository, List.of(connector), tmsSyncJobMapper, tmsFolderSyncService,
        tmsTestCaseSyncService, transactionManager, eventPublisher);
  }

  @Test
  void startSyncJob_LocalFolderOfAnotherProject_ThrowsNotFound() {
    when(integrationRepository.findByIdAndProjectIdForUpdate(INTEGRATION_ID, PROJECT_ID))
        .thenReturn(Optional.of(new Integration()));
    when(tmsTestFolderRepository.existsByIdAndProjectId(77L, PROJECT_ID)).thenReturn(false);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.startSyncJob(PROJECT_ID, INTEGRATION_ID, "remote", 77L));

    assertEquals(ErrorType.NOT_FOUND, exception.getErrorType());
    verify(tmsSyncJobRepository, never()).save(any(TmsSyncJob.class));
  }

  @Test
  void executeSync_JobAlreadyClaimedByAnotherExecutor_DoesNothing() {
    when(tmsSyncJobRepository.claimPendingJob(any(), any())).thenReturn(0);

    sut.executeSync(10L);

    verify(tmsSyncJobRepository, never()).findByIdWithIntegration(any());
    verify(tmsSyncJobRepository, never()).save(any(TmsSyncJob.class));
    verify(tmsFolderSyncService, never()).syncFolders(any(), any(), any());
  }

  @Test
  void executeSync_SameTestCaseOnDifferentPages_ProcessesItOnce() {
    var integration = new Integration();
    var folder = givenClaimedJobWithFolder(integration);

    // Page 1 references the case by numeric id, page 2 repeats it by issue key
    when(connector.fetchTestCases(integration, folder, null, 0, 50))
        .thenReturn(page(50, true, "EPMRPP-1"));
    when(connector.fetchTestCases(integration, folder, null, 50, 50))
        .thenReturn(page(2, false, "EPMRPP-1", "EPMRPP-2"));

    sut.executeSync(JOB_ID);

    verify(tmsTestCaseSyncService, times(2)).processTestCaseBatch(eq(JOB_ID), eq(PROJECT_ID),
        eq(connector), eq(integration), batchCaptor.capture(), eq(LOCAL_FOLDER_ID));
    assertEquals(
        List.of(List.of("EPMRPP-1"), List.of("EPMRPP-2")),
        batchCaptor.getAllValues().stream()
            .map(batch -> batch.stream().map(RemoteTestCase::getId).toList())
            .toList()
    );
  }

  @Test
  void executeSync_PageWithOnlyAlreadyProcessedTestCases_IsSkippedAndPaginationAdvances() {
    var integration = new Integration();
    var folder = givenClaimedJobWithFolder(integration);

    when(connector.fetchTestCases(integration, folder, null, 0, 50))
        .thenReturn(page(50, true, "EPMRPP-1"));
    when(connector.fetchTestCases(integration, folder, null, 50, 50))
        .thenReturn(page(50, true, "EPMRPP-1"));
    when(connector.fetchTestCases(integration, folder, null, 100, 50))
        .thenReturn(page(1, false, "EPMRPP-3"));

    sut.executeSync(JOB_ID);

    verify(connector, times(3)).fetchTestCases(eq(integration), eq(folder), isNull(), anyInt(), eq(50));
    verify(tmsTestCaseSyncService, times(2)).processTestCaseBatch(eq(JOB_ID), eq(PROJECT_ID),
        eq(connector), eq(integration), batchCaptor.capture(), eq(LOCAL_FOLDER_ID));
    assertEquals(
        List.of(List.of("EPMRPP-1"), List.of("EPMRPP-3")),
        batchCaptor.getAllValues().stream()
            .map(batch -> batch.stream().map(RemoteTestCase::getId).toList())
            .toList()
    );
  }

  @Test
  void executeSync_RepeatedTestCaseUpdatedBetweenPages_ProcessesNewerRevisionAgain() {
    var integration = new Integration();
    var folder = givenClaimedJobWithFolder(integration);
    var firstFetch = Instant.parse("2024-01-15T10:30:00Z");
    var older = RemoteTestCase.builder().id("EPMRPP-1").name("Older").updatedAt(firstFetch).build();
    var same = RemoteTestCase.builder().id("EPMRPP-1").name("Same").updatedAt(firstFetch).build();
    var newer = RemoteTestCase.builder().id("EPMRPP-1").name("Newer")
        .updatedAt(firstFetch.plusSeconds(60)).build();

    when(connector.fetchTestCases(integration, folder, null, 0, 50))
        .thenReturn(new FetchTestCasesResult(50, List.of(older), true));
    when(connector.fetchTestCases(integration, folder, null, 50, 50))
        .thenReturn(new FetchTestCasesResult(50, List.of(same), true));
    when(connector.fetchTestCases(integration, folder, null, 100, 50))
        .thenReturn(new FetchTestCasesResult(1, List.of(newer), false));

    sut.executeSync(JOB_ID);

    verify(tmsTestCaseSyncService, times(2)).processTestCaseBatch(eq(JOB_ID), eq(PROJECT_ID),
        eq(connector), eq(integration), batchCaptor.capture(), eq(LOCAL_FOLDER_ID));
    assertEquals(
        List.of(List.of("Older"), List.of("Newer")),
        batchCaptor.getAllValues().stream()
            .map(batch -> batch.stream().map(RemoteTestCase::getName).toList())
            .toList()
    );
  }

  private RemoteFolder givenClaimedJobWithFolder(Integration integration) {
    var project = new Project();
    project.setId(PROJECT_ID);
    var job = new TmsSyncJob();
    job.setProvider(TmsSyncProvider.QA_SPACE);
    job.setStatus(TmsSyncStatus.IN_PROGRESS);
    job.setProject(project);
    job.setIntegration(integration);
    job.setScopeConfig(new SyncScopeConfig("remote-root", LOCAL_FOLDER_ID));
    var folder = RemoteFolder.builder().id("27082").build();

    when(tmsSyncJobRepository.claimPendingJob(eq(JOB_ID), any())).thenReturn(1);
    when(tmsSyncJobRepository.findByIdWithIntegration(JOB_ID)).thenReturn(Optional.of(job));
    when(tmsSyncJobRepository.save(job)).thenReturn(job);
    when(tmsSyncJobRepository.findById(JOB_ID)).thenReturn(Optional.of(job));
    when(connector.getSupportedProvider()).thenReturn(TmsSyncProvider.QA_SPACE);
    when(connector.fetchFolderTree(integration, "remote-root")).thenReturn(List.of(folder));
    when(tmsFolderSyncService.syncFolders(job, List.of(folder), LOCAL_FOLDER_ID))
        .thenReturn(Map.of("27082", LOCAL_FOLDER_ID));
    return folder;
  }

  private static FetchTestCasesResult page(int requested, boolean hasMore, String... ids) {
    return FetchTestCasesResult.builder()
        .totalCount(requested)
        .hasMore(hasMore)
        .testCases(Arrays.stream(ids).map(id -> RemoteTestCase.builder().id(id).build()).toList())
        .build();
  }
}
