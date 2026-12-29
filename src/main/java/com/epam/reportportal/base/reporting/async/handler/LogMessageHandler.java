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

package com.epam.reportportal.base.reporting.async.handler;

import static com.epam.reportportal.base.ws.converter.converters.LogConverter.LOG_FULL_TO_LOG;

import com.epam.reportportal.base.core.configs.rabbit.DeserializablePair;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.commons.BinaryDataMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogBatchWriter;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTarget;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.persistence.service.LogTypeResolver;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.ws.converter.builders.LogFullBuilder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Handles RabbitMQ messages for saving log entries associated with test items.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Service
@RequiredArgsConstructor
public class LogMessageHandler implements ReportingMessageHandler {

  private static final Logger LOGGER = LogManager.getLogger(LogMessageHandler.class);
  private final LogTargetResolver logTargetResolver;
  private final LogBatchWriter logBatchWriter;
  private final AttachmentBinaryDataService attachmentBinaryDataService;
  private final JsonMapper objectMapper;
  private final LogTypeResolver logTypeResolver;

  @Override
  public void handleMessage(Message message) {
    String incomeMessage = new String(message.getBody(), StandardCharsets.UTF_8);
    Optional<DeserializablePair<SaveLogRQ, BinaryDataMetaInfo>> payload = retrieveMessage(
        incomeMessage);
    payload.ifPresent(p -> {
      Map<String, Object> headers = message.getMessageProperties().getHeaders();
      Long projectId = (Long) headers.get(MessageHeaders.PROJECT_ID);
      SaveLogRQ rq = p.getLeft();
      BinaryDataMetaInfo metaInfo = p.getRight();
      handleLog(rq, metaInfo, projectId);
    });
  }

  private Optional<DeserializablePair<SaveLogRQ, BinaryDataMetaInfo>> retrieveMessage(
      String message) {
    JavaType javaType = objectMapper.getTypeFactory()
        .constructParametricType(DeserializablePair.class, SaveLogRQ.class,
            BinaryDataMetaInfo.class);
    try {
      return Optional.of(objectMapper.readValue(
          message, javaType));
    } catch (JacksonException e) {
      LOGGER.error("Incorrect json format of incoming message. Discarded message: {}",
          message);
    }
    return Optional.empty();
  }

  private void handleLog(SaveLogRQ request, BinaryDataMetaInfo metaInfo, Long projectId) {
    LogTarget target = getTarget(request);
    if (!Objects.equals(target.projectId(), projectId)) {
      dropForeignLog(request, metaInfo, projectId, target);
      return;
    }
    createLog(request, target, metaInfo, projectId);
  }

  /**
   * The errors thrown here are retried: the item or the launch can be created by a message that is not handled yet.
   */
  private LogTarget getTarget(SaveLogRQ request) {
    String itemUuid = request.getItemUuid();
    if (StringUtils.isNotEmpty(itemUuid)) {
      LogTarget target = logTargetResolver.findItems(List.of(itemUuid)).get(itemUuid)
          .orElseThrow(() -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, itemUuid));
      if (target.launchId() == null) {
        throw new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND);
      }
      return target;
    }
    String launchUuid = request.getLaunchUuid();
    return logTargetResolver.findLaunches(Collections.singletonList(launchUuid)).get(launchUuid)
        .orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, launchUuid));
  }

  /**
   * The message is discarded (not retried, not parked): redelivery cannot make a launch of another project belong to
   * the project from the message header. The binary stored before the message was published is not referenced by any
   * attachment row, so it is removed here, the same way {@code attachToLog} removes it when the attachment cannot be
   * saved. A failure of the cleanup must not turn the deliberate drop into a retry.
   */
  private void dropForeignLog(SaveLogRQ request, BinaryDataMetaInfo metaInfo, Long projectId,
      LogTarget target) {
    LOGGER.warn("Discarded log '{}': launch '{}' does not belong to project '{}' from the message",
        request.getUuid(), target.launchUuid(), projectId);
    if (metaInfo == null) {
      return;
    }
    try {
      attachmentBinaryDataService.delete(metaInfo.getFileId());
      attachmentBinaryDataService.delete(metaInfo.getThumbnailFileId());
    } catch (Exception e) {
      LOGGER.warn("Unable to remove the binary of discarded log '{}'", request.getUuid(), e);
    }
  }

  private void createLog(SaveLogRQ request, LogTarget target, BinaryDataMetaInfo metaInfo,
      Long projectId) {
    LogFullBuilder builder = new LogFullBuilder()
        .addSaveLogRq(request)
        .addProjectId(projectId)
        .addLevel(logTypeResolver.resolveLogLevelFromName(projectId, request.getLevel()));
    if (target.itemId() != null) {
      builder.addTestItem(new TestItem(target.itemId()));
    } else {
      builder.addLaunch(new Launch(target.launchId()));
    }
    Log log = LOG_FULL_TO_LOG.apply(builder.get());

    if (request.getFile() == null || metaInfo == null) {
      logBatchWriter.save(log);
      return;
    }
    attachmentBinaryDataService.saveLogWithAttachment(log, metaInfo,
        AttachmentMetaInfo.builder()
            .withProjectId(projectId)
            .withLaunchId(target.launchId())
            .withItemId(target.itemId())
            .withLaunchUuid(target.launchUuid())
            .withLogUuid(log.getUuid())
            .withFileName(request.getFile().getName())
            .withCreationDate(Instant.now())
            .build());
  }
}
