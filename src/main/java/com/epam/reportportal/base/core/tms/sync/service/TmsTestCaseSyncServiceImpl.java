package com.epam.reportportal.base.core.tms.sync.service;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsAttachmentMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseActivityResourceMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseMapper;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseAttributeService;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseVersionService;
import com.epam.reportportal.base.core.tms.sync.TmsSyncConnector;
import com.epam.reportportal.base.core.tms.sync.dto.RemoteAttachment;
import com.epam.reportportal.base.core.tms.sync.dto.RemoteTestCase;
import com.epam.reportportal.base.infrastructure.persistence.binary.tms.TmsAttachmentDataStoreService;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsAttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsSyncJobRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsAttachment;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsSyncJob;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.sync.SyncError;
import com.epam.reportportal.base.model.activity.TestCaseActivityResource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class TmsTestCaseSyncServiceImpl implements TmsTestCaseSyncService {

  private static final int MAX_ATTACHMENT_SIZE = 50 * 1024 * 1024;

  private final TmsTestCaseRepository tmsTestCaseRepository;
  private final TmsTestCaseVersionService tmsTestCaseVersionService;
  private final TmsTestCaseAttributeService tmsTestCaseAttributeService;
  private final TmsAttachmentDataStoreService tmsAttachmentDataStoreService;
  private final TmsAttachmentRepository tmsAttachmentRepository;
  private final TmsSyncJobRepository tmsSyncJobRepository;
  private final TmsTestCaseMapper tmsTestCaseMapper;
  private final TmsAttachmentMapper tmsAttachmentMapper;
  private final TmsManualScenarioMapper tmsManualScenarioMapper;
  private final ProjectRepository projectRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final TmsTestCaseActivityResourceMapper tmsTestCaseActivityResourceMapper;
  private final TransactionTemplate transactionTemplate;

  public TmsTestCaseSyncServiceImpl(
      TmsTestCaseRepository tmsTestCaseRepository,
      TmsTestCaseVersionService tmsTestCaseVersionService,
      TmsTestCaseAttributeService tmsTestCaseAttributeService,
      TmsAttachmentDataStoreService tmsAttachmentDataStoreService,
      TmsAttachmentRepository tmsAttachmentRepository,
      TmsSyncJobRepository tmsSyncJobRepository,
      TmsTestCaseMapper tmsTestCaseMapper,
      TmsAttachmentMapper tmsAttachmentMapper,
      TmsManualScenarioMapper tmsManualScenarioMapper,
      ProjectRepository projectRepository,
      ApplicationEventPublisher eventPublisher,
      TmsTestCaseActivityResourceMapper tmsTestCaseActivityResourceMapper,
      PlatformTransactionManager transactionManager) {
    this.tmsTestCaseRepository = tmsTestCaseRepository;
    this.tmsTestCaseVersionService = tmsTestCaseVersionService;
    this.tmsTestCaseAttributeService = tmsTestCaseAttributeService;
    this.tmsAttachmentDataStoreService = tmsAttachmentDataStoreService;
    this.tmsAttachmentRepository = tmsAttachmentRepository;
    this.tmsSyncJobRepository = tmsSyncJobRepository;
    this.tmsTestCaseMapper = tmsTestCaseMapper;
    this.tmsAttachmentMapper = tmsAttachmentMapper;
    this.tmsManualScenarioMapper = tmsManualScenarioMapper;
    this.projectRepository = projectRepository;
    this.eventPublisher = eventPublisher;
    this.tmsTestCaseActivityResourceMapper = tmsTestCaseActivityResourceMapper;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public void processTestCaseBatch(Long jobId,
      Long projectId,
      TmsSyncConnector<Integration> connector,
      Integration integration,
      List<RemoteTestCase> originalBatch,
      Long localFolderId) {
    var organizationId = projectRepository.findById(projectId)
        .map(Project::getOrganizationId)
        .orElse(null);
    var remoteTestCaseBatch = deduplicateByExternalId(originalBatch);
    var duplicatesCount = originalBatch.size() - remoteTestCaseBatch.size();
    if (duplicatesCount > 0) {
      log.warn("Remote batch of job {} contains {} duplicate test case id(s); using one record per id",
          jobId, duplicatesCount);
    }
    var existingTestCases = loadExistingTestCasesAndBeforeSnapshots(projectId, remoteTestCaseBatch);
    var testCaseSyncContext = new TestCaseSyncContext(
        projectId, connector, integration, localFolderId
    );
    var batchProcessingResult = processRemoteTestCaseBatch(
        remoteTestCaseBatch, existingTestCases, testCaseSyncContext, duplicatesCount
    );

    try {
      transactionTemplate.execute(status -> {
        persistTestCasesAndAttachments(
            projectId,
            organizationId,
            remoteTestCaseBatch,
            existingTestCases.beforeSnapshots(),
            batchProcessingResult
        );
        return updateSyncJob(jobId, batchProcessingResult);
      });
    } catch (RuntimeException e) {
      deleteAttachments(batchProcessingResult.storedAttachmentIds());
      recordRolledBackBatch(jobId, batchProcessingResult);
      throw e;
    }
  }

  /**
   * Keeps a single record per remote id (the most recently updated one, the last one on a tie) so
   * the entity, attributes and scenario of a test case always come from the same remote record.
   */
  private List<RemoteTestCase> deduplicateByExternalId(List<RemoteTestCase> batch) {
    var byId = new LinkedHashMap<String, RemoteTestCase>();
    for (var candidate : batch) {
      byId.merge(candidate.getId(), candidate,
          (kept, next) -> isOlder(next, kept) ? kept : next);
    }
    return new ArrayList<>(byId.values());
  }

  private boolean isOlder(RemoteTestCase candidate, RemoteTestCase other) {
    return candidate.getUpdatedAt() != null && other.getUpdatedAt() != null
        && candidate.getUpdatedAt().isBefore(other.getUpdatedAt());
  }

  /**
   * Persisting a batch failed and was rolled back, so its cases that were due for import were not
   * actually imported. Count them as failed so the job statistics stay consistent.
   */
  private void recordRolledBackBatch(Long jobId, BatchProcessingResult result) {
    var rolledBack = new BatchProcessingResult(
        List.of(), Map.of(), Map.of(), List.of(),
        result.processedCount(),
        0,
        result.skippedCount(),
        result.failedCount() + result.importedCount(),
        result.errors()
    );
    try {
      transactionTemplate.execute(status -> updateSyncJob(jobId, rolledBack));
    } catch (RuntimeException statsException) {
      log.warn("Failed to record statistics of the rolled back batch for job {}", jobId, statsException);
    }
  }

  private ExistingTestCases loadExistingTestCasesAndBeforeSnapshots(
      Long projectId,
      List<RemoteTestCase> remoteTestCaseBatch) {
    var testCases = new HashMap<String, TmsTestCase>();
    var beforeSnapshots = new HashMap<String, TestCaseActivityResource>();
    var conflicts = new HashMap<String, String>();
    var externalIds = remoteTestCaseBatch.stream().map(RemoteTestCase::getId).toList();

    transactionTemplate.executeWithoutResult(status -> {
      var foundTestCases = new HashMap<String, TmsTestCase>();
      tmsTestCaseRepository.findByProjectIdAndExternalIdIn(projectId, externalIds)
          .stream()
          .collect(Collectors.groupingBy(TmsTestCase::getExternalId))
          .forEach((externalId, candidates) -> findSyncedTestCase(candidates).ifPresentOrElse(
              testCase -> foundTestCases.put(externalId, testCase),
              () -> conflicts.put(externalId, buildConflictMessage(externalId, candidates))));
      testCases.putAll(foundTestCases);

      if (!foundTestCases.isEmpty()) {
        var existingTestCaseIds = foundTestCases.values().stream().map(TmsTestCase::getId).toList();
        var defaultVersionsBefore = tmsTestCaseVersionService.getDefaultVersions(existingTestCaseIds);
        for (var entry : foundTestCases.entrySet()) {
          var testCase = entry.getValue();
          var version = defaultVersionsBefore != null ? defaultVersionsBefore.get(testCase.getId()) : null;
          beforeSnapshots.put(
              entry.getKey(),
              tmsTestCaseActivityResourceMapper.buildActivityResource(testCase, version)
          );
        }
      }
    });
    return new ExistingTestCases(testCases, beforeSnapshots, conflicts);
  }

  /**
   * {@code externalId} is not unique and users can set it too, so an equal id alone does not prove
   * that the test case came from the remote system. Only the sync sets {@code sourceUpdatedAt}.
   *
   * @return the only test case created by the sync, or empty if there is none or more than one
   */
  private Optional<TmsTestCase> findSyncedTestCase(List<TmsTestCase> candidates) {
    var synced = candidates.stream()
        .filter(testCase -> testCase.getSourceUpdatedAt() != null)
        .toList();
    return synced.size() == 1 ? Optional.of(synced.getFirst()) : Optional.empty();
  }

  private String buildConflictMessage(String externalId, List<TmsTestCase> candidates) {
    var displayIds = candidates.stream()
        .map(TmsTestCase::getDisplayId)
        .sorted(Comparator.nullsLast(Comparator.naturalOrder()))
        .toList();
    return "Test case is not synced: externalId '" + externalId + "' is already used by "
        + displayIds + ". Change externalId of these test cases and run the sync again";
  }

  private BatchProcessingResult processRemoteTestCaseBatch(
      List<RemoteTestCase> remoteTestCaseBatch,
      ExistingTestCases existingTestCases,
      TestCaseSyncContext context,
      int duplicatesCount) {
    var testCasesToSave = new ArrayList<TmsTestCase>();
    var isNewTestCaseMap = new HashMap<String, Boolean>();
    var attachmentsByTestCaseId = new HashMap<String, List<TmsAttachment>>();
    var storedAttachmentIds = new ArrayList<String>();
    var errors = new ArrayList<SyncError>();
    // Dropped duplicates still count as processed (and skipped) so job totals match the remote page.
    var processedCount = duplicatesCount;
    var importedCount = 0;
    var skippedCount = duplicatesCount;
    var failedCount = 0;

    for (var remoteTestCase : remoteTestCaseBatch) {
      processedCount++;
      var conflict = existingTestCases.conflicts().get(remoteTestCase.getId());
      if (conflict != null) {
        log.warn("{}", conflict);
        failedCount++;
        errors.add(new SyncError(remoteTestCase.getId(), conflict, null));
        continue;
      }
      var testCaseAttachmentIds = new ArrayList<String>();
      try {
        var testCaseSyncResult = processTestCase(
            context, remoteTestCase, existingTestCases.testCases().get(remoteTestCase.getId()),
            errors, testCaseAttachmentIds
        );
        if (testCaseSyncResult.processed()) {
          importedCount++;
          testCasesToSave.add(testCaseSyncResult.testCase());
          isNewTestCaseMap.put(remoteTestCase.getId(), testCaseSyncResult.isNew());
          storedAttachmentIds.addAll(testCaseAttachmentIds);
          if (CollectionUtils.isNotEmpty(testCaseSyncResult.attachments())) {
            attachmentsByTestCaseId.put(remoteTestCase.getId(), testCaseSyncResult.attachments());
          }
        } else {
          skippedCount++;
        }
      } catch (Exception e) {
        deleteAttachments(testCaseAttachmentIds);
        log.error("Failed to sync test case: {}", remoteTestCase.getId(), e);
        failedCount++;
        errors.add(
            new SyncError(remoteTestCase.getId(), e.getMessage(), ExceptionUtils.getStackTrace(e)));
      }
    }
    return new BatchProcessingResult(
        testCasesToSave,
        isNewTestCaseMap,
        attachmentsByTestCaseId,
        storedAttachmentIds,
        processedCount,
        importedCount,
        skippedCount,
        failedCount,
        errors
    );
  }

  /**
   * The test cases to save were read in an earlier transaction, so their {@code position} can be
   * stale: a reorder of the folder may have committed since. Locks the folders like a reorder does,
   * then takes the current position of each existing test case; a test case that changes its folder
   * has no position in the new one.
   */
  private void keepCurrentCustomOrder(Long projectId, List<TmsTestCase> testCases) {
    var existingIds = testCases.stream()
        .map(TmsTestCase::getId)
        .filter(Objects::nonNull)
        .toList();
    if (existingIds.isEmpty()) {
      return;
    }
    var folderIds = new HashSet<>(
        tmsTestCaseRepository.findTestFolderIdsByProjectIdAndIds(projectId, existingIds));
    testCases.stream()
        .map(TmsTestCase::getTestFolder)
        .filter(Objects::nonNull)
        .map(TmsTestFolder::getId)
        .filter(Objects::nonNull)
        .forEach(folderIds::add);
    tmsTestCaseRepository.lockTestFoldersForCustomOrder(projectId, folderIds);

    var currentById = new HashMap<Long, Object[]>();
    tmsTestCaseRepository.findFolderAndPositionByProjectIdAndIds(projectId, existingIds)
        .forEach(row -> currentById.put(((Number) row[0]).longValue(), row));
    for (var testCase : testCases) {
      var current = testCase.getId() != null ? currentById.get(testCase.getId()) : null;
      if (current == null) {
        continue;
      }
      var currentFolderId = current[1] != null ? ((Number) current[1]).longValue() : null;
      var sameFolder = testCase.getTestFolder() != null
          && Objects.equals(currentFolderId, testCase.getTestFolder().getId());
      testCase.setPosition(sameFolder && current[2] != null
          ? ((Number) current[2]).longValue()
          : null);
    }
  }

  private void persistTestCasesAndAttachments(
      Long projectId,
      Long organizationId,
      List<RemoteTestCase> remoteTestCaseBatch,
      Map<String, TestCaseActivityResource> beforeSnapshots,
      BatchProcessingResult batchProcessingResult) {
    var allAttachments = batchProcessingResult.attachmentsByTestCaseId()
        .values()
        .stream()
        .flatMap(List::stream)
        .toList();
    if (!allAttachments.isEmpty()) {
      tmsAttachmentRepository.saveAll(allAttachments);
    }

    if (batchProcessingResult.testCasesToSave().isEmpty()) {
      return;
    }

    keepCurrentCustomOrder(projectId, batchProcessingResult.testCasesToSave());
    var savedTestCasesByExternalId = tmsTestCaseRepository.saveAll(batchProcessingResult.testCasesToSave())
        .stream()
        .collect(Collectors.toMap(
            TmsTestCase::getExternalId,
            Function.identity(),
            (tc1, tc2) -> tc1)
        );
    for (var remoteTestCase : remoteTestCaseBatch) {
      createOrUpdateScenarioAndActivity(
          projectId,
          organizationId,
          remoteTestCase,
          savedTestCasesByExternalId,
          beforeSnapshots,
          batchProcessingResult
      );
    }
  }

  private void createOrUpdateScenarioAndActivity(
      Long projectId,
      Long organizationId,
      RemoteTestCase remoteTestCase,
      Map<String, TmsTestCase> savedTestCasesByExternalId,
      Map<String, TestCaseActivityResource> beforeSnapshots,
      BatchProcessingResult batchProcessingResult) {
    var isTestCaseNew = batchProcessingResult.isNewTestCaseMap().get(remoteTestCase.getId());
    if (isTestCaseNew == null) {
      return;
    }

    var tmsTestCase = savedTestCasesByExternalId.get(remoteTestCase.getId());
    if (tmsTestCase == null) {
      return;
    }

    createTestCaseAttributes(projectId, tmsTestCase, remoteTestCase);
    var attachmentIds = batchProcessingResult.attachmentsByTestCaseId()
        .getOrDefault(remoteTestCase.getId(), List.of())
        .stream()
        .map(TmsAttachment::getId)
        .toList();
    var manualScenarioRQ = tmsManualScenarioMapper.convertFromRemote(remoteTestCase, attachmentIds);
    var version = isTestCaseNew
        ? tmsTestCaseVersionService.createDefaultTestCaseVersion(projectId, tmsTestCase, manualScenarioRQ)
        : tmsTestCaseVersionService.updateDefaultTestCaseVersion(projectId, tmsTestCase, manualScenarioRQ);
    publishTestCaseActivityEvent(
        organizationId,
        remoteTestCase.getId(),
        isTestCaseNew,
        beforeSnapshots.get(remoteTestCase.getId()),
        tmsTestCase,
        version
    );
  }

  private void createTestCaseAttributes(
      Long projectId,
      TmsTestCase tmsTestCase,
      RemoteTestCase remoteTestCase) {
    if (CollectionUtils.isNotEmpty(remoteTestCase.getLabels())) {
      var attributeRQs = remoteTestCase.getLabels().stream()
          .map(label -> TmsTestCaseAttributeRQ.builder().key(label).build())
          .toList();
      if (CollectionUtils.isNotEmpty(attributeRQs)) {
        tmsTestCaseAttributeService.createTestCaseAttributes(projectId, tmsTestCase, attributeRQs);
      }
    }
  }

  private void publishTestCaseActivityEvent(
      Long organizationId,
      String externalId,
      boolean isTestCaseNew,
      TestCaseActivityResource beforeSnapshot,
      TmsTestCase tmsTestCase,
      TmsTestCaseVersion version) {
    var afterSnapshot = tmsTestCaseActivityResourceMapper.buildActivityResource(tmsTestCase, version);
    if (isTestCaseNew) {
      var importedEvent = tmsTestCaseActivityResourceMapper.buildTestCaseImportedEvent(
          null, "System", organizationId, afterSnapshot
      );
      eventPublisher.publishEvent(importedEvent);
    } else if (beforeSnapshot != null) {
      var fieldChangedEvents = tmsTestCaseActivityResourceMapper.buildTestCaseFieldChangedEvents(
          null, "System", organizationId, beforeSnapshot, afterSnapshot
      );
      fieldChangedEvents.forEach(eventPublisher::publishEvent);
    }
  }

  private TmsSyncJob updateSyncJob(Long jobId, BatchProcessingResult batchProcessingResult) {
    var job = tmsSyncJobRepository.findById(jobId).orElseThrow();
    job.getCounters().setProcessed(
        job.getCounters().getProcessed() + batchProcessingResult.processedCount());
    job.getCounters().setImported(
        job.getCounters().getImported() + batchProcessingResult.importedCount());
    job.getCounters().setSkipped(
        job.getCounters().getSkipped() + batchProcessingResult.skippedCount());
    job.getCounters().setFailed(job.getCounters().getFailed() + batchProcessingResult.failedCount());
    if (!batchProcessingResult.errors().isEmpty()) {
      job.getErrorLog().getErrors().addAll(batchProcessingResult.errors());
    }
    return tmsSyncJobRepository.save(job);
  }

  private TestCaseSyncResult processTestCase(
      TestCaseSyncContext context,
      RemoteTestCase remoteTestCase,
      TmsTestCase existing,
      List<SyncError> errors,
      List<String> storedAttachmentIds) {

    var needsUpdate = existing == null || existing.getSourceUpdatedAt() == null
        || remoteTestCase.getUpdatedAt() == null
        || remoteTestCase.getUpdatedAt().isAfter(existing.getSourceUpdatedAt());

    if (!needsUpdate) {
      return new TestCaseSyncResult(false, false, null, List.of());
    }

    var attachmentSyncResult = processAttachments(
        context, remoteTestCase, errors, storedAttachmentIds
    );
    if (!attachmentSyncResult.allAttachmentsDownloaded()) {
      throw new IllegalStateException("Failed to download all attachments for test case "
          + remoteTestCase.getId());
    }

    var isNew = (existing == null);
    var testCase = tmsTestCaseMapper.convertFromRemote(
        remoteTestCase, existing, context.projectId(), context.localFolderId());

    return new TestCaseSyncResult(true, isNew, testCase, attachmentSyncResult.attachments());
  }

  private AttachmentSyncResult processAttachments(
      TestCaseSyncContext context,
      RemoteTestCase remoteTestCase,
      List<SyncError> errors,
      List<String> storedAttachmentIds) {

    var testCaseAttachments = new ArrayList<TmsAttachment>();
    var allAttachmentsDownloaded = true;
    if (remoteTestCase.getAttachments() != null) {
      for (var remoteAttachment : remoteTestCase.getAttachments()) {
        var attachment = processAttachment(
            context, remoteTestCase, remoteAttachment, errors, storedAttachmentIds
        );
        if (attachment != null) {
          testCaseAttachments.add(attachment);
        } else {
          allAttachmentsDownloaded = false;
        }
      }
    }
    return new AttachmentSyncResult(testCaseAttachments, allAttachmentsDownloaded);
  }

  private TmsAttachment processAttachment(
      TestCaseSyncContext context,
      RemoteTestCase remoteTestCase,
      RemoteAttachment remoteAttachment,
      List<SyncError> errors,
      List<String> storedAttachmentIds) {

    try {
      if (remoteAttachment.getSize() != null
          && remoteAttachment.getSize() > MAX_ATTACHMENT_SIZE) {
        throw new IOException("Attachment size exceeds the maximum allowed size of "
            + MAX_ATTACHMENT_SIZE + " bytes");
      }

      try (var inputStream = context.connector().downloadAttachment(
          context.integration(), remoteAttachment.getContentUrl())) {
        var bytes = readAttachmentBytes(inputStream);
        var fileId = tmsAttachmentDataStoreService.save(
            buildStorageKey(context.projectId(), remoteAttachment.getFilename()),
            new ByteArrayInputStream(bytes)
        );
        storedAttachmentIds.add(fileId);
        String thumbnailId = null;
        if (isImage(remoteAttachment.getMimeType())) {
          try {
            thumbnailId = tmsAttachmentDataStoreService.saveThumbnail(
                buildThumbnailStorageKey(context.projectId(), remoteAttachment.getFilename()),
                new ByteArrayInputStream(bytes)
            );
            if (thumbnailId != null) {
              storedAttachmentIds.add(thumbnailId);
            }
          } catch (Exception e) {
            log.warn("Failed to create thumbnail for attachment {} in test case {}",
                remoteAttachment.getId(), remoteTestCase.getId(), e);
          }
        }
        return tmsAttachmentMapper.convertFromRemote(
            remoteAttachment, fileId, thumbnailId, context.projectId());
      }
    } catch (Exception e) {
      log.warn("Failed to sync attachment {} for test case {}", remoteAttachment.getId(),
          remoteTestCase.getId(), e);
      errors.add(new SyncError(remoteAttachment.getId(),
          "Attachment sync failed: " + e.getMessage(), null));
      return null;
    }
  }

  private void deleteAttachments(List<String> attachmentIds) {
    for (var attachmentId : attachmentIds) {
      try {
        tmsAttachmentDataStoreService.delete(attachmentId);
      } catch (Exception e) {
        log.error("Failed to delete attachment {} after TMS sync failure", attachmentId, e);
      }
    }
  }

  private String buildStorageKey(Long projectId, String originalFilename) {
    return Paths.get(
        String.valueOf(projectId),
        UUID.randomUUID() + "_" + sanitizeOriginalFilename(originalFilename)
    ).toString();
  }

  private String buildThumbnailStorageKey(Long projectId, String originalFilename) {
    return Paths.get(
        String.valueOf(projectId),
        "thumbnail_" + UUID.randomUUID() + "_" + sanitizeOriginalFilename(originalFilename)
    ).toString();
  }

  private String sanitizeOriginalFilename(String originalFilename) {
    var filename = FilenameUtils.getName(StringUtils.defaultString(originalFilename));
    return StringUtils.isBlank(filename) ? "attachment" : filename.replaceAll("[^a-zA-Z0-9.-]", "_");
  }

  private byte[] readAttachmentBytes(InputStream inputStream) throws IOException {
    try (var outputStream = new ByteArrayOutputStream()) {
      var buffer = new byte[8192];
      int bytesRead;
      while ((bytesRead = inputStream.read(buffer)) != -1) {
        if (outputStream.size() > MAX_ATTACHMENT_SIZE - bytesRead) {
          throw new IOException("Attachment size exceeds the maximum allowed size of "
              + MAX_ATTACHMENT_SIZE + " bytes");
        }
        outputStream.write(buffer, 0, bytesRead);
      }
      return outputStream.toByteArray();
    }
  }

  private boolean isImage(String contentType) {
    return contentType != null && (contentType.equalsIgnoreCase("image/jpeg")
        || contentType.equalsIgnoreCase("image/png")
        || contentType.equalsIgnoreCase("image/jpg"));
  }

  private record ExistingTestCases(
      Map<String, TmsTestCase> testCases,
      Map<String, TestCaseActivityResource> beforeSnapshots,
      Map<String, String> conflicts
  ) {}

  private record BatchProcessingResult(
      List<TmsTestCase> testCasesToSave,
      Map<String, Boolean> isNewTestCaseMap,
      Map<String, List<TmsAttachment>> attachmentsByTestCaseId,
      List<String> storedAttachmentIds,
      int processedCount,
      int importedCount,
      int skippedCount,
      int failedCount,
      List<SyncError> errors
  ) {}

  private record TestCaseSyncContext(
      Long projectId,
      TmsSyncConnector<Integration> connector,
      Integration integration,
      Long localFolderId
  ) {}

  private record TestCaseSyncResult(
      boolean processed,
      boolean isNew,
      TmsTestCase testCase,
      List<TmsAttachment> attachments
  ) {}

  private record AttachmentSyncResult(
      List<TmsAttachment> attachments,
      boolean allAttachmentsDownloaded
  ) {}
}
