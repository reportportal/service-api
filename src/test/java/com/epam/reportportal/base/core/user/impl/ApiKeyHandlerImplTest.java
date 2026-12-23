package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.events.domain.ApiKeyCreatedEvent;
import com.epam.reportportal.base.core.events.domain.ApiKeyDeletedEvent;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.ApiKeyRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ApiKey;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.activity.ApiKeyActivityResource;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ApiKeyHandlerImplTest {

  private final ReportPortalUser actor =
      getRpUser("actor", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.EDITOR, 1L);

  @Mock
  private ApiKeyRepository apiKeyRepository;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @InjectMocks
  private ApiKeyHandlerImpl handler;

  @Test
  void createApiKeyNotValidName() {
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createApiKey("", actor)
    );
    assertEquals(
        "Error in handled Request. Please, check specified parameters: 'API Key name should have size from 1 to 40 characters.'",
        exception.getMessage()
    );
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void createApiKeyWhenValidShouldPublishCreatedEvent() {
    // Given
    when(apiKeyRepository.save(any(ApiKey.class))).thenAnswer(invocation -> {
      ApiKey apiKey = invocation.getArgument(0);
      apiKey.setId(5L);
      return apiKey;
    });

    // When
    var response = handler.createApiKey("ci-token", actor);

    // Then
    var captor = ArgumentCaptor.forClass(ApiKeyCreatedEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    var event = captor.getValue();
    assertThat(event.getApiKeyActivityResource())
        .isEqualTo(new ApiKeyActivityResource(5L, "ci-token", actor.getUserId()));
    assertThat(event.getUserId()).isEqualTo(actor.getUserId());
    assertThat(event.getUserLogin()).isEqualTo("actor");
    assertThat(event.getOccurredAt()).isEqualTo(response.getCreatedAt());
  }

  @Test
  void deleteApiKeyWhenKeyExistsShouldPublishDeletedEventWithKeyName() {
    // Given
    var apiKey = new ApiKey();
    apiKey.setId(9L);
    apiKey.setName("old-key");
    apiKey.setUserId(42L);
    when(apiKeyRepository.findByIdAndUserId(9L, 42L)).thenReturn(Optional.of(apiKey));

    // When
    handler.deleteApiKey(9L, 42L, actor);

    // Then
    verify(apiKeyRepository).deleteById(9L);
    var captor = ArgumentCaptor.forClass(ApiKeyDeletedEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    var event = captor.getValue();
    assertThat(event.getBefore()).isEqualTo(new ApiKeyActivityResource(9L, "old-key", 42L));
    assertThat(event.getUserId()).isEqualTo(actor.getUserId());
    assertThat(event.getUserLogin()).isEqualTo("actor");
  }

  @Test
  void deleteApiKeyWhenKeyNotFoundShouldNotPublishEvent() {
    // Given
    when(apiKeyRepository.findByIdAndUserId(9L, 42L)).thenReturn(Optional.empty());

    // When / Then
    assertThrows(ReportPortalException.class, () -> handler.deleteApiKey(9L, 42L, actor));
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void generateApiKeyValidName() throws NoSuchAlgorithmException {
    String apikey = handler.generateApiKey("name");

    String[] nameChecksum = apikey.split("_", 2);
    byte[] checksumBytes = Base64.getUrlDecoder().decode(nameChecksum[1]);
    byte[] actualUuid = Arrays.copyOf(checksumBytes, 16);
    byte[] actualHash = Arrays.copyOfRange(checksumBytes, 16, checksumBytes.length);

    byte[] nameBytes = nameChecksum[0].getBytes(StandardCharsets.UTF_8);
    ByteBuffer nameUuidBb = ByteBuffer.wrap(new byte[nameBytes.length + actualUuid.length]);
    nameUuidBb.put(nameBytes);
    nameUuidBb.put(actualUuid);
    MessageDigest digest = MessageDigest.getInstance("SHA3-256");
    byte[] expected = digest.digest(nameUuidBb.array());
    assertArrayEquals(actualHash, expected);
  }

}
