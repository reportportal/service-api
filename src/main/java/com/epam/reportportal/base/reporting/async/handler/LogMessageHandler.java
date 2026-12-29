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
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTargets;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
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
      handleLog(rq, metaInfo, projectId, isRedelivered(message));
    });
  }

  /**
   * Saves consecutive logs with one statement. Only plain logs with a known target are saved together. Any other
   * message (redelivered, with an attachment, with an unknown item, wrong) is handled alone at its place in the order, and so is
   * each log of a group which the database has not accepted.
   */
  @Override
  public void handleMessages(List<Message> messages,
      BiConsumer<List<Message>, Exception> onHandled) {
    List<Log> logs = messages.size() > 1 ? toPlainLogs(messages) : Collections.singletonList(null);
    int from = 0;
    while (from < messages.size()) {
      int to = from;
      while (to < messages.size() && logs.get(to) != null) {
        to++;
      }
      if (to - from > 1) {
        saveTogether(messages.subList(from, to), logs.subList(from, to), onHandled);
      } else {
        to = from + 1;
        ReportingMessageHandler.super.handleMessages(messages.subList(from, to), onHandled);
      }
      from = to;
    }
  }

  private void saveTogether(List<Message> messages, List<Log> logs,
      BiConsumer<List<Message>, Exception> onHandled) {
    boolean saved = false;
    Exception failure = null;
    try {
      saved = logBatchWriter.saveAtOnce(logs);
    } catch (RuntimeException e) {
      failure = e;
    }
    if (saved || failure != null) {
      onHandled.accept(messages, failure);
    } else {
      ReportingMessageHandler.super.handleMessages(messages, onHandled);
    }
  }

  /**
   * Returns a log for each message, {@code null} if the message must be handled alone.
   */
  private List<Log> toPlainLogs(List<Message> messages) {
    List<SaveLogRQ> requests = messages.stream().map(this::readPlainRequest).toList();
    LogTargets items = logTargetResolver.findItems(uuids(requests, SaveLogRQ::getItemUuid));
    LogTargets launches = logTargetResolver.findLaunches(uuids(requests,
        request -> StringUtils.isEmpty(request.getItemUuid()) ? request.getLaunchUuid() : null));
    List<Log> logs = new ArrayList<>(messages.size());
    for (int i = 0; i < messages.size(); i++) {
      logs.add(requests.get(i) == null ? null
          : toPlainLog(requests.get(i), messages.get(i), items, launches));
    }
    return logs;
  }

  private List<String> uuids(List<SaveLogRQ> requests, Function<SaveLogRQ, String> uuid) {
    return requests.stream().filter(Objects::nonNull).map(uuid).filter(StringUtils::isNotEmpty)
        .toList();
  }

  private SaveLogRQ readPlainRequest(Message message) {
    if (isRedelivered(message)) {
      return null;
    }
    try {
      var payload = readMessage(new String(message.getBody(), StandardCharsets.UTF_8));
      SaveLogRQ request = payload.getLeft();
      return hasAttachment(request, payload.getRight()) ? null : request;
    } catch (RuntimeException e) {
      // the same error is reported when the message is handled alone
      return null;
    }
  }

  private Log toPlainLog(SaveLogRQ request, Message message, LogTargets items,
      LogTargets launches) {
    try {
      Long projectId = (Long) message.getMessageProperties().getHeaders()
          .get(MessageHeaders.PROJECT_ID);
      LogTarget target = (StringUtils.isNotEmpty(request.getItemUuid())
          ? items.get(request.getItemUuid()) : launches.get(request.getLaunchUuid())).orElse(null);
      if (target == null || target.launchId() == null
          || !Objects.equals(target.projectId(), projectId)) {
        return null;
      }
      return toLog(request, target, projectId);
    } catch (RuntimeException e) {
      // the same error is reported when the message is handled alone
      return null;
    }
  }

  private DeserializablePair<SaveLogRQ, BinaryDataMetaInfo> readMessage(String message) {
    JavaType javaType = objectMapper.getTypeFactory()
        .constructParametricType(DeserializablePair.class, SaveLogRQ.class,
            BinaryDataMetaInfo.class);
    return objectMapper.readValue(message, javaType);
  }

  private Optional<DeserializablePair<SaveLogRQ, BinaryDataMetaInfo>> retrieveMessage(
      String message) {
    try {
      return Optional.of(readMessage(message));
    } catch (JacksonException e) {
      LOGGER.error("Incorrect json format of incoming message. Discarded message: {}",
          message);
    }
    return Optional.empty();
  }

  private boolean isRedelivered(Message message) {
    return Boolean.TRUE.equals(message.getMessageProperties().getRedelivered());
  }

  private void handleLog(SaveLogRQ request, BinaryDataMetaInfo metaInfo, Long projectId,
      boolean redelivered) {
    LogTarget target = getTarget(request);
    if (!Objects.equals(target.projectId(), projectId)) {
      dropForeignLog(request, metaInfo, projectId, target);
      return;
    }
    createLog(request, target, metaInfo, projectId, redelivered);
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

  private boolean hasAttachment(SaveLogRQ request, BinaryDataMetaInfo metaInfo) {
    return request.getFile() != null && metaInfo != null;
  }

  private Log toLog(SaveLogRQ request, LogTarget target, Long projectId) {
    LogFullBuilder builder = new LogFullBuilder()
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

  /**
   * A redelivered message can be already handled: only its acknowledgement was lost.
   */
  private void createLog(SaveLogRQ request, LogTarget target, BinaryDataMetaInfo metaInfo,
      Long projectId, boolean redelivered) {
    Log log = toLog(request, target, projectId);
    if (redelivered && logBatchWriter.isStored(log)) {
      LOGGER.info("Log '{}' is already stored, the redelivered message is skipped", log.getUuid());
      return;
    }
    if (!hasAttachment(request, metaInfo)) {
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
