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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;

import com.epam.reportportal.base.core.events.domain.ApiKeyCreatedEvent;
import com.epam.reportportal.base.core.events.domain.ApiKeyDeletedEvent;
import com.epam.reportportal.base.core.user.ApiKeyHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.ApiKeyRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ApiKey;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.ApiKeyRS;
import com.epam.reportportal.base.model.ApiKeysRS;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.ws.converter.converters.ApiKeyConverter;
import com.google.common.annotations.VisibleForTesting;
import jakarta.xml.bind.DatatypeConverter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Default implementation of {@link ApiKeyHandler}
 *
 * @author Andrei Piankouski
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ApiKeyHandlerImpl implements ApiKeyHandler {

  private static final String DELIMITER = "_";

  private static final String FORBIDDEN_SYMBOLS_PATTERN = "[ _]";
  private static final String REPLACE_PATTERN = "-";

  private static final int KEY_MIN_LENGTH = 1;
  private static final int KEY_MAX_LENGTH = 40;

  private final ApiKeyRepository apiKeyRepository;
  private final ApplicationEventPublisher eventPublisher;

  @Override
  public ApiKeyRS createApiKey(String name, ReportPortalUser user) {
    Long userId = user.getUserId();
    name = name.trim();
    validateKeyName(name, userId);

    String apiToken = generateApiKey(name);
    String hashedApiToken = getHash(apiToken);

    ApiKey apiKey = new ApiKey();
    apiKey.setName(name);
    apiKey.setCreatedAt(Instant.now());
    apiKey.setUserId(userId);
    apiKey.setHash(hashedApiToken);

    apiKeyRepository.save(apiKey);
    eventPublisher.publishEvent(
        new ApiKeyCreatedEvent(ApiKeyConverter.TO_ACTIVITY_RESOURCE.apply(apiKey), userId, user.getUsername(),
            apiKey.getCreatedAt()));

    ApiKeyRS apiKeyRS = ApiKeyConverter.TO_RESOURCE.apply(apiKey);
    apiKeyRS.setApiKey(apiToken);
    return apiKeyRS;
  }

  @Override
  public OperationCompletionRS deleteApiKey(Long id, Long userId, ReportPortalUser user) {
    ApiKey apiKey = apiKeyRepository.findByIdAndUserId(id, userId)
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND, "Api key"));
    var deletedKey = ApiKeyConverter.TO_ACTIVITY_RESOURCE.apply(apiKey);
    apiKeyRepository.deleteById(id);
    eventPublisher.publishEvent(new ApiKeyDeletedEvent(deletedKey, user.getUserId(), user.getUsername()));
    return new OperationCompletionRS("Api key with ID = '" + id + "' was successfully deleted.");
  }

  @Override
  public ApiKeysRS getAllUsersApiKeys(Long userId) {
    List<ApiKey> apiKeys = apiKeyRepository.findByUserId(userId);
    ApiKeysRS apiKeysRS = new ApiKeysRS();
    apiKeysRS.setApiKeys(
        apiKeys.stream().map(ApiKeyConverter.TO_RESOURCE).toList());
    return apiKeysRS;
  }

  private void validateKeyName(String keyName, Long userId) {
    expect(KEY_MIN_LENGTH <= keyName.length() && keyName.length() <= KEY_MAX_LENGTH,
        Predicates.equalTo(true)).verify(BAD_REQUEST_ERROR,
        Suppliers.formattedSupplier("API Key name should have size from {} to {} characters.",
            KEY_MIN_LENGTH, KEY_MAX_LENGTH)
    );
    expect(apiKeyRepository.existsByNameAndUserId(keyName, userId),
        Predicates.equalTo(false)).verify(BAD_REQUEST_ERROR,
        Suppliers.formattedSupplier("API Key with the same name already exists.")
    );
  }

  @VisibleForTesting
  String generateApiKey(String keyName) {
    keyName = keyName.replaceAll(FORBIDDEN_SYMBOLS_PATTERN, REPLACE_PATTERN)
        .replaceAll(",", "");
    byte[] keyBytes = keyName.getBytes(StandardCharsets.UTF_8);

    UUID uuid = UUID.randomUUID();
    byte[] uuidBytes = convertUUIDToBytes(uuid);
    byte[] keyUuidBytes = ArrayUtils.addAll(keyBytes, uuidBytes);
    byte[] hash = DigestUtils.sha3_256(keyUuidBytes);
    byte[] uuidHashBytes = ArrayUtils.addAll(uuidBytes, hash);

    return keyName + DELIMITER + Base64.getUrlEncoder().withoutPadding()
        .encodeToString(uuidHashBytes);
  }

  private String getHash(String key) {
    return DatatypeConverter.printHexBinary(DigestUtils.sha3_256(key));
  }

  private static byte[] convertUUIDToBytes(UUID uuid) {
    ByteBuffer bb = ByteBuffer.wrap(new byte[16]);
    bb.putLong(uuid.getMostSignificantBits());
    bb.putLong(uuid.getLeastSignificantBits());
    return bb.array();
  }
}
