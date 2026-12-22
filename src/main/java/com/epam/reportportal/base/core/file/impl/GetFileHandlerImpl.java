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

package com.epam.reportportal.base.core.file.impl;

import com.epam.reportportal.base.core.file.GetFileHandler;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.binary.UserBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentStreamMetadata;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.BinaryData;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Default implementation of {@link com.epam.reportportal.base.core.file.GetFileHandler} that retrieves files from MinIO
 * storage.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Service
@RequiredArgsConstructor
public class GetFileHandlerImpl implements GetFileHandler {

  private final UserRepository userRepository;

  private final UserBinaryDataService userDataStoreService;

  private final AttachmentBinaryDataService attachmentBinaryDataService;

  @Override
  public BinaryData getUserPhoto(Long userId, boolean loadThumbnail) {
    var user = userRepository.findById(userId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.USER_NOT_FOUND, userId));

    return userDataStoreService.loadUserPhoto(user, loadThumbnail);
  }

  @Override
  public BinaryData loadFileById(Long fileId, MembershipDetails membershipDetails) {
    return attachmentBinaryDataService.load(fileId, membershipDetails);
  }

  @Override
  public AttachmentStreamMetadata getFileMetadataForStreaming(
      Long fileId,
      MembershipDetails membershipDetails
  ) {
    return attachmentBinaryDataService.getMetadataForStreaming(fileId, membershipDetails);
  }

  @Override
  public BinaryData loadFileForStreaming(
      AttachmentStreamMetadata metadata,
      long offset,
      long length
  ) {
    return attachmentBinaryDataService.loadForStreaming(metadata, offset, length);
  }

}
