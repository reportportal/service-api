/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.binary;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogBatchWriter;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.Attachment;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class CreateLogAttachmentServiceTest {

  @Mock
  private AttachmentRepository attachmentRepository;

  @Mock
  private LogBatchWriter logBatchWriter;

  @InjectMocks
  private CreateLogAttachmentService createLogAttachmentService;

  @Test
  void createAttachmentPositive() {
    Attachment attachment = getAttachment();
    attachment.setId(5L);
    when(logBatchWriter.linkAttachment(1L, 5L)).thenReturn(true);

    createLogAttachmentService.create(attachment, 1L);

    verify(attachmentRepository).save(attachment);
  }

  @Test
  void createAttachmentOnNotExistLog() {
    when(logBatchWriter.linkAttachment(1L, null)).thenReturn(false);
    Attachment attachment = getAttachment();

    assertThrows(ReportPortalException.class,
        () -> createLogAttachmentService.create(attachment, 1L));
  }

  @Test
  void createAttachmentWithLog() {
    Attachment attachment = getAttachment();
    Log log = new Log();

    createLogAttachmentService.createWithLog(attachment, log);

    InOrder inOrder = inOrder(attachmentRepository, logBatchWriter);
    inOrder.verify(attachmentRepository).save(attachment);
    inOrder.verify(logBatchWriter).insert(List.of(log));
    assertSame(attachment, log.getAttachment());
  }

  private Attachment getAttachment() {
    Attachment attachment = new Attachment();
    attachment.setFileId("fileId");
    attachment.setThumbnailId("thumbnailId");
    attachment.setContentType("contentType");
    return attachment;
  }
}
