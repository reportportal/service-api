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

package com.epam.reportportal.base.reporting.async.producer;

import static com.epam.reportportal.base.reporting.async.config.RabbitManagementConfiguration.REPLY_TIMEOUT_MS;
import static com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration.DEFAULT_CONSISTENT_HASH_ROUTING_KEY;
import static com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration.REPORTING_EXCHANGE;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.configs.rabbit.DeserializablePair;
import com.epam.reportportal.base.core.log.CreateLogEntry;
import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.core.log.CreateLogResult;
import com.epam.reportportal.base.core.log.impl.SaveLogBinaryDataTaskAsync;
import com.epam.reportportal.base.infrastructure.persistence.commons.BinaryDataMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.EntryCreatedAsyncRS;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import com.google.common.collect.Lists;
import com.rabbitmq.client.Channel;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import jakarta.inject.Provider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Publishes log-save messages to the RabbitMQ reporting exchange.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Service
public class LogProducer implements CreateLogHandler {

  private static final Logger LOGGER = LoggerFactory.getLogger(LogProducer.class);

  /**
   * Messages published before waiting for the confirms: limits what one timeout or closed channel can affect.
   */
  static final int CONFIRM_BATCH_SIZE = 100;

  @Autowired
  private Provider<SaveLogBinaryDataTaskAsync> saveLogBinaryDataTask;

  @Autowired
  @Qualifier("saveLogsTaskExecutor")
  private TaskExecutor taskExecutor;

  @Autowired
  @Qualifier(value = "rabbitTemplate")
  private RabbitTemplate rabbitTemplate;


  @Nonnull
  @Override
  public EntryCreatedAsyncRS createLog(@Nonnull SaveLogRQ request, @Nullable MultipartFile file,
      MembershipDetails membershipDetails) {

    assignUuid(request);

    if (file != null) {
      CompletableFuture.supplyAsync(saveLogBinaryDataTask.get()
              .withRequest(request)
              .withFile(file)
              .withProjectId(membershipDetails.getProjectId()), taskExecutor)
          .exceptionally(e -> {
            // the response is already sent, so keep the log text even if the attachment is lost
            LOGGER.error("Unable to save binary data of log '{}', publishing it without attachment",
                request.getUuid(), e);
            return null;
          })
          .thenAccept(metaInfo -> sendMessage(request, metaInfo, membershipDetails.getProjectId()))
          .exceptionally(e -> {
            LOGGER.error("Unable to publish log '{}' to the reporting exchange", request.getUuid(),
                e);
            return null;
          });
    } else {
      sendMessage(request, null, membershipDetails.getProjectId());
    }

    EntryCreatedAsyncRS response = new EntryCreatedAsyncRS();
    response.setId(request.getUuid());
    return response;
  }

  /**
   * Log message that is ready to be published.
   */
  private record LogMessage(int position, String logUuid, Message message) {

  }

  /**
   * Checks and converts all the logs first and publishes them after that, so a wrong log cannot interrupt the
   * publishing of the others. The confirms are awaited once for many messages, but each log gets its own result: a
   * client that sends a refused log again must not duplicate the accepted ones. Logs with files are published when the
   * file is stored, as single ones.
   */
  @Nonnull
  @Override
  public List<CreateLogResult> createLogs(@Nonnull List<CreateLogEntry> entries,
      MembershipDetails membershipDetails) {
    CreateLogResult[] results = new CreateLogResult[entries.size()];
    List<LogMessage> messages = new ArrayList<>(entries.size());
    for (int i = 0; i < results.length; i++) {
      SaveLogRQ request = entries.get(i).request();
      try {
        if (entries.get(i).file() != null) {
          results[i] = CreateLogResult.accepted(
              createLog(request, entries.get(i).file(), membershipDetails).getId());
        } else {
          assignUuid(request);
          messages.add(new LogMessage(i, request.getUuid(),
              toMessage(request, membershipDetails.getProjectId())));
        }
      } catch (RuntimeException e) {
        results[i] = CreateLogResult.failed(e);
      }
    }
    Lists.partition(messages, CONFIRM_BATCH_SIZE).forEach(chunk -> publish(chunk, results));
    return Arrays.asList(results);
  }

  private void publish(List<LogMessage> messages, CreateLogResult[] results) {
    BatchConfirms confirms = new BatchConfirms();
    boolean allAccepted = false;
    RuntimeException error = null;
    try {
      allAccepted = Boolean.TRUE.equals(rabbitTemplate.invoke(operations -> {
        for (LogMessage message : messages) {
          confirms.expect(operations.execute(Channel::getNextPublishSeqNo), message.position());
          operations.send(REPORTING_EXCHANGE, DEFAULT_CONSISTENT_HASH_ROUTING_KEY,
              message.message());
        }
        return operations.waitForConfirms(REPLY_TIMEOUT_MS);
      }, confirms::ack, confirms::nack));
    } catch (RuntimeException e) {
      error = e;
    }

    boolean anySent = messages.stream().map(LogMessage::position).anyMatch(confirms::isSent);
    for (LogMessage message : messages) {
      if (anySent && !confirms.isSent(message.position())) {
        // the channel was closed by another message, this one has not been published at all
        publish(List.of(message), results);
      } else {
        results[message.position()] = getResult(message, confirms, allAccepted, error);
      }
    }
  }

  private CreateLogResult getResult(LogMessage message, BatchConfirms confirms,
      boolean allAccepted, RuntimeException error) {
    boolean unconfirmed = !confirms.isSent(message.position()) || confirms.isUnconfirmed(message.position());
    if (unconfirmed && error != null) {
      return CreateLogResult.failed(error);
    }
    if (confirms.isRejected(message.position()) || unconfirmed && !allAccepted) {
      return CreateLogResult.failed(
          PublisherConfirms.rejectedMessage(RequestType.LOG, message.logUuid()));
    }
    return CreateLogResult.accepted(message.logUuid());
  }

  private void assignUuid(SaveLogRQ request) {
    if (!StringUtils.hasText(request.getUuid())) {
      request.setUuid(UUID.randomUUID().toString());
    }
  }

  public void sendMessage(SaveLogRQ request, BinaryDataMetaInfo metaInfo, Long projectId) {
    final String launchUuid = getLaunchUuid(request);

    rabbitTemplate.invoke(operations -> {
      rabbitTemplate.convertAndSend(
          REPORTING_EXCHANGE,
          DEFAULT_CONSISTENT_HASH_ROUTING_KEY,
          DeserializablePair.of(request, metaInfo),
          message -> addHeaders(message, request, launchUuid, projectId)
      );
      PublisherConfirms.waitForConfirms(operations, RequestType.LOG, request.getUuid());
      return null;
    });
  }

  private Message toMessage(SaveLogRQ request, Long projectId) {
    final String launchUuid = getLaunchUuid(request);
    return addHeaders(rabbitTemplate.getMessageConverter()
            .toMessage(DeserializablePair.of(request, null), new MessageProperties()),
        request, launchUuid, projectId);
  }

  private String getLaunchUuid(SaveLogRQ request) {
    return ofNullable(request.getLaunchUuid()).orElseThrow(
        () -> new ReportPortalException(
            ErrorType.BAD_REQUEST_ERROR, "Launch UUID should not be null or empty."));
  }

  private Message addHeaders(Message message, SaveLogRQ request, String launchUuid,
      Long projectId) {
    Map<String, Object> headers = message.getMessageProperties().getHeaders();
    headers.put(MessageHeaders.HASH_ON, launchUuid);
    headers.put(MessageHeaders.REQUEST_TYPE, RequestType.LOG);
    headers.put(MessageHeaders.PROJECT_ID, projectId);
    headers.put(MessageHeaders.ITEM_ID, request.getItemUuid());
    return message;
  }

}
