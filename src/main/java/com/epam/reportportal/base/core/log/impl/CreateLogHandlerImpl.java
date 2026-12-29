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

package com.epam.reportportal.base.core.log.impl;

import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.ws.converter.converters.LogConverter.LOG_FULL_TO_LOG;

import com.epam.reportportal.base.core.log.CreateLogEntry;
import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.core.log.CreateLogResult;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTarget;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTargets;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.service.LogTypeResolver;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.EntryCreatedAsyncRS;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.ws.converter.builders.LogFullBuilder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Create log handler. Save log and binary data related to it
 *
 * @author Henadzi Vrubleuski
 * @author Andrei Varabyeu
 */
@Service
@Primary
public class CreateLogHandlerImpl implements CreateLogHandler {

  private static final Logger LOGGER = LoggerFactory.getLogger(CreateLogHandlerImpl.class);

  private final LogTargetResolver logTargetResolver;

  private final LogRepository logRepository;

  private final AttachmentBinaryDataService attachmentBinaryDataService;

  private final LogTypeResolver logTypeResolver;

  private final TaskExecutor taskExecutor;

  @Autowired
  public CreateLogHandlerImpl(LogTargetResolver logTargetResolver, LogRepository logRepository,
      AttachmentBinaryDataService attachmentBinaryDataService, LogTypeResolver logTypeResolver,
      @Qualifier("saveLogsTaskExecutor") TaskExecutor taskExecutor) {
    this.logTargetResolver = logTargetResolver;
    this.logRepository = logRepository;
    this.attachmentBinaryDataService = attachmentBinaryDataService;
    this.logTypeResolver = logTypeResolver;
    this.taskExecutor = taskExecutor;
  }

  /**
   * Accepted log that is not saved yet.
   */
  private record NewLog(Log log, LogTarget target, MultipartFile file) {

  }

  @Override
  @Nonnull
  public EntryCreatedAsyncRS createLog(@Nonnull SaveLogRQ request, MultipartFile file,
      MembershipDetails membershipDetails) {
    CreateLogResult result = createLogs(List.of(new CreateLogEntry(request, file)),
        membershipDetails).getFirst();
    if (result.isFailed()) {
      throw result.error();
    }
    return new EntryCreatedAsyncRS(result.id());
  }

  @Override
  @Nonnull
  public List<CreateLogResult> createLogs(@Nonnull List<CreateLogEntry> entries,
      MembershipDetails membershipDetails) {
    final Long projectId = membershipDetails.getProjectId();
    final LogTargets items = logTargetResolver.findItems(
        entries.stream().map(entry -> entry.request().getItemUuid()).toList());
    final LogTargets launches = logTargetResolver.findLaunches(entries.stream()
        .map(CreateLogEntry::request)
        .filter(request -> items.isMissing(request.getItemUuid()))
        .map(SaveLogRQ::getLaunchUuid)
        .toList());

    final List<CreateLogResult> results = new ArrayList<>(entries.size());
    final List<NewLog> newLogs = new ArrayList<>(entries.size());
    for (CreateLogEntry entry : entries) {
      try {
        LogTarget target = getTarget(entry.request(), projectId, items, launches);
        Log log = buildLog(entry.request(), target, projectId);
        newLogs.add(new NewLog(log, target, entry.file()));
        results.add(CreateLogResult.accepted(log.getUuid()));
      } catch (RuntimeException e) {
        results.add(CreateLogResult.failed(e));
      }
    }
    newLogs.forEach(this::saveAsync);
    return results;
  }

  /**
   * Every log is checked on its own: logs of one batch can name the same item and different launches.
   */
  private LogTarget getTarget(SaveLogRQ request, Long projectId, LogTargets items,
      LogTargets launches) {
    final LogTarget target = items.get(request.getItemUuid())
        .map(item -> {
          if (item.launchId() == null) {
            throw new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND);
          }
          if (StringUtils.isNotBlank(request.getLaunchUuid())) {
            expect(item.launchUuid(), Predicates.equalTo(request.getLaunchUuid()))
                .verify(ACCESS_DENIED);
          }
          return item;
        })
        .or(() -> launches.get(request.getLaunchUuid()))
        .orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND,
            request.getLaunchUuid()));
    expect(target.projectId(), Predicates.equalTo(projectId)).verify(ACCESS_DENIED);
    return target;
  }

  private Log buildLog(SaveLogRQ request, LogTarget target, Long projectId) {
    final LogFullBuilder builder = new LogFullBuilder()
        .addSaveLogRq(request)
        .addProjectId(projectId)
        .addLevel(logTypeResolver.resolveLogLevelFromName(projectId, request.getLevel()));
    if (target.itemId() != null) {
      builder.addTestItem(new TestItem(target.itemId()));
    } else {
      builder.addLaunch(new Launch(target.launchId()));
    }
    return LOG_FULL_TO_LOG.apply(builder.get());
  }

  private void saveAsync(NewLog newLog) {
    CompletableFuture.supplyAsync(() -> logRepository.saveAndFlush(newLog.log()), taskExecutor)
        .thenAcceptAsync(savedLog -> {
          if (newLog.file() != null) {
            saveBinaryData(newLog.file(), newLog.target(), savedLog);
          }
        }, taskExecutor)
        .exceptionally(e -> {
          LOGGER.error("Failed to save log with attachments", e);
          return null;
        });
  }

  private void saveBinaryData(MultipartFile file, LogTarget target, Log savedLog) {
    attachmentBinaryDataService.saveFileAndAttachToLog(file, AttachmentMetaInfo.builder()
        .withProjectId(target.projectId())
        .withLaunchId(target.launchId())
        .withLaunchUuid(target.launchUuid())
        .withItemId(target.itemId())
        .withLogId(savedLog.getId())
        .withLogUuid(savedLog.getUuid())
        .withFileName(file.getOriginalFilename())
        .withCreationDate(Instant.now())
        .build());
  }
}
