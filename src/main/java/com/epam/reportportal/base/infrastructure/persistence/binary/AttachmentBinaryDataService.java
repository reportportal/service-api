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

import com.epam.reportportal.base.infrastructure.persistence.commons.BinaryDataMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentStreamMetadata;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.BinaryData;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import java.util.Optional;
import org.springframework.web.multipart.MultipartFile;


/**
 * Per-attachment read and write to binary storage.
 *
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
public interface AttachmentBinaryDataService {

  Optional<BinaryDataMetaInfo> saveAttachment(AttachmentMetaInfo attachmentMetaInfo,
      MultipartFile file);

  void saveFileAndAttachToLog(MultipartFile file, AttachmentMetaInfo attachmentMetaInfo);

  void attachToLog(BinaryDataMetaInfo binaryDataMetaInfo, AttachmentMetaInfo attachmentMetaInfo);

  /**
   * Saves a new log together with the attachment of an already stored file. If the attachment cannot be saved, the log
   * is saved without it, the file is removed and the error is thrown.
   *
   * @param log                new log
   * @param binaryDataMetaInfo stored file
   * @param attachmentMetaInfo attachment details, the log ID is not needed
   */
  void saveLogWithAttachment(Log log, BinaryDataMetaInfo binaryDataMetaInfo,
      AttachmentMetaInfo attachmentMetaInfo);

  BinaryData load(Long fileId, MembershipDetails membershipDetails);

  BinaryData loadForStreaming(Long fileId, MembershipDetails membershipDetails);

  AttachmentStreamMetadata getMetadataForStreaming(Long fileId,
      MembershipDetails membershipDetails);

  BinaryData loadForStreaming(AttachmentStreamMetadata metadata, long offset, long length);

  void delete(String fileId);
}
