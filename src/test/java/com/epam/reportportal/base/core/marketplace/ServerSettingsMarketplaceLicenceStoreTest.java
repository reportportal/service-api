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

package com.epam.reportportal.base.core.marketplace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.ServerSettingsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ServerSettings;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.util.text.BasicTextEncryptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Licence credentials in {@code server_settings}, encrypted with the same
 * {@link BasicTextEncryptor} integration credentials already use.
 */
class ServerSettingsMarketplaceLicenceStoreTest {

  private static final String CUSTOMER = "acme-gmbh";
  private static final String PRIVATE_KEY =
      "3sBz1kL1YkKcW5m6bqXo8t0kQmHb8bYxfF0oQ0v1cGZ2Uq2rV9d0oQ5j3nGkD0Ff4dQ0KpWq1sJ8xZlA9dTgQg==";

  private final Map<String, ServerSettings> rows = new HashMap<>();
  private ServerSettingsRepository repository;
  private BasicTextEncryptor encryptor;
  private ServerSettingsMarketplaceLicenceStore store;

  @BeforeEach
  void setUp() {
    rows.clear();
    repository = mock(ServerSettingsRepository.class);
    when(repository.findByKey(anyString()))
        .thenAnswer(invocation -> Optional.ofNullable(rows.get(invocation.getArgument(0))));
    when(repository.save(any(ServerSettings.class))).thenAnswer(invocation -> {
      var saved = invocation.getArgument(0, ServerSettings.class);
      rows.put(saved.getKey(), saved);
      return saved;
    });
    doAnswer(invocation -> rows.remove(invocation.getArgument(0, ServerSettings.class).getKey()))
        .when(repository).delete(any(ServerSettings.class));
    encryptor = encryptorWith("the-instance-secret");
    store = new ServerSettingsMarketplaceLicenceStore(repository, encryptor);
  }

  private static BasicTextEncryptor encryptorWith(String password) {
    var textEncryptor = new BasicTextEncryptor();
    textEncryptor.setPassword(password);
    return textEncryptor;
  }

  @Test
  void credentialsSurviveTheRoundTrip() {
    store.save(CUSTOMER, PRIVATE_KEY);

    var loaded = store.credentials().orElseThrow();
    assertEquals(CUSTOMER, loaded.customerId());
    assertEquals(PRIVATE_KEY, loaded.privateKey());
    assertEquals(Optional.of(CUSTOMER), store.customerId());
  }

  @Test
  void anInstanceThatWasNeverConfiguredHoldsNothing() {
    assertTrue(store.credentials().isEmpty());
    assertTrue(store.customerId().isEmpty());
  }

  @Test
  void savingAgainReplacesWhatWasThere() {
    store.save(CUSTOMER, PRIVATE_KEY);
    store.save("other-gmbh", "b3RoZXIta2V5");

    var loaded = store.credentials().orElseThrow();
    assertEquals("other-gmbh", loaded.customerId());
    assertEquals("b3RoZXIta2V5", loaded.privateKey());
  }

  /** Not just unreadable: the ciphertext must not stay in the table after an admin removes it. */
  @Test
  void clearingRemovesBothRows() {
    store.save(CUSTOMER, PRIVATE_KEY);

    store.clear();

    assertTrue(store.credentials().isEmpty());
    assertTrue(store.customerId().isEmpty());
    assertTrue(rows.isEmpty(), rows.keySet().toString());
  }

  @Test
  void clearingAnInstanceThatHoldsNothingIsNotAnError() {
    store.clear();

    assertTrue(store.customerId().isEmpty());
  }

  @Test
  void thePrivateKeyIsEncryptedAtRest() {
    store.save(CUSTOMER, PRIVATE_KEY);

    var persisted = rows.get(ServerSettingsMarketplaceLicenceStore.PRIVATE_KEY_KEY).getValue();
    assertNotEquals(PRIVATE_KEY, persisted);
    assertFalse(persisted.contains(PRIVATE_KEY.substring(0, 16)), persisted);
    // Same secret, independent encryptor: the row is real ciphertext, not an unrelated blob.
    assertEquals(PRIVATE_KEY, encryptorWith("the-instance-secret").decrypt(persisted));
  }

  @Test
  void credentialsThatCannotBeDecryptedAreReportedRatherThanReturnedAsGarbage() {
    store.save(CUSTOMER, PRIVATE_KEY);
    var afterPasswordChange =
        new ServerSettingsMarketplaceLicenceStore(repository, encryptorWith("a-different-secret"));

    var thrown = assertThrows(ReportPortalException.class, afterPasswordChange::credentials);
    assertEquals(ErrorType.MARKETPLACE_LICENCE_NOT_CONFIGURED, thrown.getErrorType());
  }

  /**
   * The case that made the test above flaky: a wrong secret whose decryption happens to end in
   * valid padding, so it returns random bytes instead of failing. Found by trying secrets, which
   * takes a few hundred attempts on average.
   */
  @Test
  void credentialsThatDecryptToGarbageAreReportedRatherThanReturned() {
    store.save(CUSTOMER, PRIVATE_KEY);
    var stored = rows.get(ServerSettingsMarketplaceLicenceStore.PRIVATE_KEY_KEY).getValue();
    var wrongSecret = secretThatDecryptsWithoutError(stored);
    var afterPasswordChange =
        new ServerSettingsMarketplaceLicenceStore(repository, encryptorWith(wrongSecret));

    var thrown = assertThrows(ReportPortalException.class, afterPasswordChange::credentials);
    assertEquals(ErrorType.MARKETPLACE_LICENCE_NOT_CONFIGURED, thrown.getErrorType());
  }

  private static String secretThatDecryptsWithoutError(String ciphertext) {
    for (var attempt = 0; attempt < 100_000; attempt++) {
      var secret = "a-different-secret-" + attempt;
      try {
        encryptorWith(secret).decrypt(ciphertext);
        return secret;
      } catch (EncryptionOperationNotPossibleException e) {
        // the usual outcome of a wrong secret; try the next one
      }
    }
    throw new IllegalStateException("no secret decrypted the ciphertext without an error");
  }

  /**
   * {@code ServerSettingsRepositoryCustomImpl.selectServerSettings} — what {@code GET /settings}
   * renders — returns every row whose key starts with {@code server.}. Licence rows must not be in
   * that answer at all, encrypted or not, so they are keyed outside the prefix.
   */
  @Test
  void licenceRowsAreOutsideTheKeyPrefixTheSettingsEndpointReturns() {
    store.save(CUSTOMER, PRIVATE_KEY);

    assertFalse(rows.isEmpty());
    rows.keySet().forEach(key -> assertFalse(key.startsWith("server."), key));
  }
}
