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

package com.epam.reportportal.base.reporting.async.handler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.configs.rabbit.DeserializablePair;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.commons.BinaryDataMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogBatchWriter;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTarget;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTargets;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.persistence.service.LogTypeResolver;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.json.JsonMapper;

class LogMessageHandlerTest {

  private final LogTargetResolver logTargetResolver = mock(LogTargetResolver.class);
  private final LogBatchWriter logBatchWriter = mock(LogBatchWriter.class);
  private final AttachmentBinaryDataService attachmentBinaryDataService =
      mock(AttachmentBinaryDataService.class);
  private final LogTypeResolver logTypeResolver = mock(LogTypeResolver.class);
  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  private final LogMessageHandler handler = new LogMessageHandler(logTargetResolver,
      logBatchWriter, attachmentBinaryDataService, jsonMapper, logTypeResolver);

  @Test
  void launchLogOfAnotherProjectIsDropped() {
    launchIsFound(2L);

    handler.handleMessage(message(1L, "launch-uuid", null));

    verifyNoInteractions(logBatchWriter, attachmentBinaryDataService);
  }

  @Test
  void binaryOfDroppedForeignLogIsDeleted() {
    launchIsFound(2L);

    handler.handleMessage(message(1L, "launch-uuid", null,
        new BinaryDataMetaInfo("file-id", "thumb-id", "image/png", 10L)));

    verify(attachmentBinaryDataService).delete("file-id");
    verify(attachmentBinaryDataService).delete("thumb-id");
    verifyNoInteractions(logBatchWriter);
  }

  @Test
  void failedBinaryCleanupDoesNotFailTheDrop() {
    launchIsFound(2L);
    org.mockito.Mockito.doThrow(new RuntimeException("boom")).when(attachmentBinaryDataService)
        .delete("file-id");

    handler.handleMessage(message(1L, "launch-uuid", null,
        new BinaryDataMetaInfo("file-id", null, "image/png", 10L)));

    verifyNoInteractions(logBatchWriter);
  }

  @Test
  void itemLogOfOwnProjectIsSaved() {
    itemIsFound(1L);

    handler.handleMessage(message(1L, "launch-uuid", "item-uuid"));

    verify(logBatchWriter).save(any(Log.class));
  }

  @Test
  void itemLogOfAnotherProjectIsDropped() {
    itemIsFound(2L);

    handler.handleMessage(message(1L, "launch-uuid", "item-uuid"));

    verifyNoInteractions(logBatchWriter, attachmentBinaryDataService);
  }

  @Test
  void launchLogOfOwnProjectIsSaved() {
    launchIsFound(1L);

    handler.handleMessage(message(1L, "launch-uuid", null));

    verify(logBatchWriter).save(any(Log.class));
  }

  private void launchIsFound(Long projectId) {
    when(logTargetResolver.findLaunches(List.of("launch-uuid"))).thenReturn(new LogTargets(
        Map.of("launch-uuid", new LogTarget(null, 1L, "launch-uuid", projectId)), Map.of()));
  }

  private void itemIsFound(Long projectId) {
    when(logTargetResolver.findItems(List.of("item-uuid"))).thenReturn(new LogTargets(
        Map.of("item-uuid", new LogTarget(3L, 1L, "launch-uuid", projectId)), Map.of()));
  }

  private Message message(Long projectId, String launchUuid, String itemUuid) {
    return message(projectId, launchUuid, itemUuid, null);
  }

  private Message message(Long projectId, String launchUuid, String itemUuid,
      BinaryDataMetaInfo metaInfo) {
    SaveLogRQ rq = new SaveLogRQ();
    rq.setUuid("log-uuid");
    rq.setLaunchUuid(launchUuid);
    rq.setItemUuid(itemUuid);
    rq.setLevel("error");
    rq.setMessage("message");
    rq.setLogTime(Instant.now());
    String body = jsonMapper.writeValueAsString(
        DeserializablePair.of(rq, metaInfo));
    MessageProperties properties = new MessageProperties();
    properties.setHeader(MessageHeaders.PROJECT_ID, projectId);
    return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
  }
}
