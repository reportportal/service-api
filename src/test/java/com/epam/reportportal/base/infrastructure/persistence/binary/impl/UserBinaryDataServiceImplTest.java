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

package com.epam.reportportal.base.infrastructure.persistence.binary.impl;

import static com.epam.reportportal.base.infrastructure.persistence.binary.impl.DataStoreUtils.ATTACHMENT_CONTENT_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.binary.DataStoreService;
import com.epam.reportportal.base.infrastructure.persistence.entity.Metadata;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.util.FeatureFlagHandler;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserBinaryDataServiceImplTest {

  private static final byte[] PHOTO = {1, 2, 3};

  @Mock
  private DataStoreService dataStoreService;

  @Mock
  private FeatureFlagHandler featureFlagHandler;

  private UserBinaryDataServiceImpl service;

  private User user;

  @BeforeEach
  void setUp() {
    service = new UserBinaryDataServiceImpl(dataStoreService, featureFlagHandler);
    user = new User();
    user.setId(2L);
    user.setMetadata(new Metadata(new HashMap<>(Map.of(ATTACHMENT_CONTENT_TYPE, "image/png"))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void shouldFailWithNotFoundWhenUserHasNoPhoto(boolean loadThumbnail) {
    var exception = assertThrows(ReportPortalException.class, () -> service.loadUserPhoto(user, loadThumbnail));

    assertThat(exception.getErrorType()).isEqualTo(ErrorType.NOT_FOUND);
    verifyNoInteractions(dataStoreService);
  }

  @Test
  void shouldLoadThumbnail() throws IOException {
    user.setAttachment("photo");
    user.setAttachmentThumbnail("thumbnail");
    when(dataStoreService.load("thumbnail")).thenReturn(Optional.of(new ByteArrayInputStream(PHOTO)));

    var result = service.loadUserPhoto(user, true);

    assertThat(result.getInputStream().readAllBytes()).isEqualTo(PHOTO);
    assertThat(result.getContentType()).isEqualTo("image/png");
    assertThat(result.getLength()).isEqualTo(PHOTO.length);
  }

  @Test
  void shouldLoadFullSizePhotoWhenThumbnailIsMissing() throws IOException {
    user.setAttachment("photo");
    when(dataStoreService.load("photo")).thenReturn(Optional.of(new ByteArrayInputStream(PHOTO)));

    var result = service.loadUserPhoto(user, true);

    assertThat(result.getInputStream().readAllBytes()).isEqualTo(PHOTO);
  }
}
