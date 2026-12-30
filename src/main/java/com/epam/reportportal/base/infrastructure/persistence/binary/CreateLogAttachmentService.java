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

import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogBatchWriter;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.Attachment;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and links log attachments to persisted log entries.
 *
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Service
@Transactional
public class CreateLogAttachmentService {

  private final AttachmentRepository attachmentRepository;
  private final LogBatchWriter logBatchWriter;

  @Autowired
  public CreateLogAttachmentService(AttachmentRepository attachmentRepository,
      LogBatchWriter logBatchWriter) {
    this.attachmentRepository = attachmentRepository;
    this.logBatchWriter = logBatchWriter;
  }

  /**
   * Saves the attachment and links it to an existing log.
   *
   * @param attachment new attachment
   * @param logId      ID of the log
   */
  public void create(Attachment attachment, Long logId) {
    attachmentRepository.save(attachment);
    if (!logBatchWriter.linkAttachment(logId, attachment.getId())) {
      throw new ReportPortalException(ErrorType.LOG_NOT_FOUND, logId);
    }
  }

  /**
   * Saves the attachment together with its log.
   *
   * @param attachment new attachment
   * @param log        new log
   */
  public void createWithLog(Attachment attachment, Log log) {
    attachmentRepository.save(attachment);
    log.setAttachment(attachment);
    logBatchWriter.insert(List.of(log));
  }
}
