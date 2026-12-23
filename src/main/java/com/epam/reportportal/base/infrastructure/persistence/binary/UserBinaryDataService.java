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

import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.BinaryData;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import java.io.InputStream;
import org.springframework.web.multipart.MultipartFile;

/**
 * Persists and loads user profile photos and related binary data.
 *
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
public interface UserBinaryDataService {

  void saveUserPhoto(User user, MultipartFile file);

  void saveUserPhoto(User user, BinaryData binaryData);

  void saveUserPhoto(User user, InputStream inputStream, String contentType);

  /**
   * Loads the custom photo uploaded for the user.
   *
   * @param user          {@link User}
   * @param loadThumbnail true to load the thumbnail instead of the full-size photo
   * @return {@link BinaryData}
   * @throws com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException if the user has no photo
   */
  BinaryData loadUserPhoto(User user, boolean loadThumbnail);

  public void deleteUserPhoto(User user);
}
