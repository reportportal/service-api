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

package com.epam.reportportal.base.core.marketplace.handler;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.events.domain.PluginUploadedEvent;
import com.epam.reportportal.base.core.marketplace.Ed25519MarketplaceLicence;
import com.epam.reportportal.base.core.marketplace.LicenceJwt;
import com.epam.reportportal.base.core.marketplace.MarketplaceArtifactFetcher;
import com.epam.reportportal.base.core.marketplace.MarketplaceClient;
import com.epam.reportportal.base.core.marketplace.MarketplaceLicence;
import com.epam.reportportal.base.core.marketplace.MarketplaceLicenceCredentials;
import com.epam.reportportal.base.core.marketplace.MarketplaceLicenceStore;
import com.epam.reportportal.base.core.marketplace.ProductVersion;
import com.epam.reportportal.base.core.marketplace.ServerSettingsMarketplaceLicenceStore;
import com.epam.reportportal.base.core.marketplace.exception.LicenceFailure;
import com.epam.reportportal.base.core.marketplace.exception.LicenceRejectedException;
import com.epam.reportportal.base.core.marketplace.exception.MarketplaceException;
import com.epam.reportportal.base.core.marketplace.exception.PluginRemovedException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryNotFoundException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryProtocolException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryResponseException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryUnreachableException;
import com.epam.reportportal.base.core.marketplace.exception.VersionBlockedException;
import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import com.epam.reportportal.base.core.plugin.PluginStateChangedMessage;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ServerSettingsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ServerSettings;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.marketplace.MarketplaceArtifact;
import com.epam.reportportal.base.model.marketplace.MarketplaceCompatibility;
import com.epam.reportportal.base.model.marketplace.MarketplaceInstallRQ;
import com.epam.reportportal.base.model.marketplace.MarketplaceVersionDetail;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.jasypt.util.text.BasicTextEncryptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The install flow, whose order is the safety property: nothing reaches PF4J until a downloaded
 * artifact has matched the checksum the registry published for it.
 */
class InstallMarketplacePluginHandlerTest {

  private static final String PLUGIN_ID = "jira";
  private static final byte[] JAR = "a plugin jar".getBytes(StandardCharsets.UTF_8);
  private static final byte[] TAMPERED = "a tampered jar".getBytes(StandardCharsets.UTF_8);

  private MarketplaceClient client;
  private MarketplaceArtifactFetcher fetcher;
  private MarketplaceLicence licence;
  private Pf4jPluginBox pluginBox;
  private IntegrationTypeRepository integrationTypeRepository;
  private ApplicationEventPublisher eventPublisher;
  private ReportPortalUser user;
  private byte[] uploaded;

  @TempDir
  Path pluginsTempDir;

  @BeforeEach
  void setUp() {
    client = mock(MarketplaceClient.class);
    fetcher = mock(MarketplaceArtifactFetcher.class);
    licence = mock(MarketplaceLicence.class);
    pluginBox = mock(Pf4jPluginBox.class);
    integrationTypeRepository = mock(IntegrationTypeRepository.class);
    eventPublisher = mock(ApplicationEventPublisher.class);
    user = mock(ReportPortalUser.class);
    uploaded = null;
    when(client.registryHost()).thenReturn("marketplace.reportportal.io");
    when(user.getUserId()).thenReturn(7L);
    when(user.getUsername()).thenReturn("admin");
    when(integrationTypeRepository.save(any(IntegrationType.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    // The jar arrives as a stream that is closed before any verify() can read it, so its bytes are
    // captured here — "reached PF4J with the verified bytes" is the claim under test.
    when(pluginBox.uploadPlugin(anyString(), any(InputStream.class))).thenAnswer(invocation -> {
      uploaded = invocation.getArgument(1, InputStream.class).readAllBytes();
      return installedType();
    });
    downloads(JAR);
  }

  private InstallMarketplacePluginHandlerImpl handler(String productVersion) {
    var created = new InstallMarketplacePluginHandlerImpl(client, fetcher,
        new ProductVersion(productVersion), licence, pluginBox, integrationTypeRepository,
        eventPublisher);
    // The staging directory is a @Value field, so a hand-built handler has to be told where it
    // is; a real one gets rp.plugins.temp.path. Pointed at a per-test directory so nothing here
    // touches the system temp either.
    ReflectionTestUtils.setField(created, "pluginsTempPath", pluginsTempDir.toString());
    return created;
  }

  private InstallMarketplacePluginHandlerImpl handler() {
    return handler("25.2");
  }

  /** Makes the fetcher write the given bytes to whatever path the handler chose. */
  private void downloads(byte[] bytes) {
    org.mockito.Mockito.doAnswer(invocation -> {
      Files.write(invocation.getArgument(1, Path.class), bytes);
      return null;
    }).when(fetcher).fetch(anyString(), any(Path.class));
  }

  private static IntegrationType installedType() {
    var type = new IntegrationType();
    type.setId(42L);
    type.setName("jira");
    var details = new IntegrationTypeDetails();
    details.setDetails(new HashMap<>());
    type.setDetails(details);
    return type;
  }

  private static String sha256(byte[] bytes) {
    try {
      var digest = MessageDigest.getInstance("SHA-256").digest(bytes);
      var hex = new StringBuilder();
      for (var b : digest) {
        hex.append(String.format("%02x", b));
      }
      return hex.toString();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static MarketplaceVersionDetail version(String access, String range, String sha256,
      boolean blocked, String blockReason) {
    return new MarketplaceVersionDetail(PLUGIN_ID, "JIRA", "1.4.2", "desc", null, null, null,
        range == null ? null : new MarketplaceCompatibility(range), null, access, null, "official",
        blocked, blocked ? Instant.EPOCH : null, blockReason, null, sha256, null,
        List.of(), null, null, null);
  }

  /** A version as a ceiling-aware registry sends it; any argument may be null. */
  private static MarketplaceVersionDetail capped(String declared, String effective,
      String ceiling, String reason) {
    return new MarketplaceVersionDetail(PLUGIN_ID, "JIRA", "1.4.2", "desc", null, null, null,
        declared == null ? null : new MarketplaceCompatibility(declared), null, "public", null,
        "official", false, null, null, null, sha256(JAR), null, List.of(),
        effective == null ? null : new MarketplaceCompatibility(effective), ceiling, reason);
  }

  private void registryServes(MarketplaceVersionDetail detail) {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenReturn(detail);
  }

  private void publicPluginAt(String url) {
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any()))
        .thenReturn(new MarketplaceArtifact(url, null));
  }

  private ReportPortalException install() {
    return assertThrows(ReportPortalException.class,
        () -> handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));
  }

  // --- the one step that must never be reordered ------------------------------------------------

  @Test
  void checksumMismatchAbortsBeforePf4jIsTouchedAndLeavesNoTamperedFile() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    downloads(TAMPERED);
    final var target = ArgumentCaptor.forClass(Path.class);

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_CHECKSUM_MISMATCH, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
    verifyNoInteractions(eventPublisher);
    verify(integrationTypeRepository, never()).save(any(IntegrationType.class));
    // The bytes that failed verification are the ones that must not survive on disk.
    verify(fetcher).fetch(anyString(), target.capture());
    assertTrue(Files.notExists(target.getValue()), "tampered artifact left on disk");
  }

  @Test
  void checksumTheRegistryDidNotPublishRefusesRatherThanSkippingVerification() {
    registryServes(version("public", ">=25.1", " ", false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_CHECKSUM_MISMATCH, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void checksumComparisonIgnoresHexCase() {
    registryServes(
        version("public", ">=25.1", sha256(JAR).toUpperCase(java.util.Locale.ROOT), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    verify(pluginBox, times(1)).uploadPlugin(anyString(), any(InputStream.class));
  }

  // --- the compatibility gate -------------------------------------------------------------------

  @Test
  void incompatibleVersionIsRefusedNamingTheFailedBound() {
    registryServes(version("public", ">=25.1, <26.0", sha256(JAR), false, null));

    var thrown = assertThrows(ReportPortalException.class,
        () -> handler("26.4").install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("26.4"), thrown.getMessage());
    assertTrue(thrown.getMessage().contains(">=25.1, <26.0"), thrown.getMessage());
    assertTrue(thrown.getMessage().contains("<26.0"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
  }

  @Test
  void unknownProductVersionIsRefusedRatherThanGuessed() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));

    var thrown = assertThrows(ReportPortalException.class,
        () -> handler(null).install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
  }

  @Test
  void unreadableCompatibilityRangeIsRefusedRatherThanGuessed() {
    registryServes(version("public", ">=next", sha256(JAR), false, null));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void absentCompatibilityRangeIsRefusedRatherThanGuessed() {
    registryServes(version("public", null, sha256(JAR), false, null));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  // --- the operator ceiling -----------------------------------------------------------------

  private ReportPortalException installOn(String productVersion) {
    return assertThrows(ReportPortalException.class,
        () -> handler(productVersion).install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));
  }

  private void installsOn(String productVersion) {
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    handler(productVersion).install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);
    verify(pluginBox, times(1)).uploadPlugin(anyString(), any(InputStream.class));
  }

  @Test
  void ceilingThatExcludesTheRunningReleaseRefusesQuotingTheOperator() {
    registryServes(capped(">=25.1", ">=25.1, <27.0", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("27.1");

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().endsWith("jira 1.4.2 only works with ReportPortal versions"
        + " below 27.0, and this server runs 27.1. The marketplace set this limit. Their reason:"
        + " RP 27.0 removes ExtensionPoint X"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
  }

  @Test
  void ceilingWithoutAReasonSaysSoRatherThanQuotingNothing() {
    registryServes(capped(">=25.1", ">=25.1, <27.0", "<27.0", " "));

    var thrown = installOn("27.1");

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().endsWith("this server runs 27.1. The marketplace set this"
        + " limit."), thrown.getMessage());
  }

  @Test
  void anInclusiveCeilingReadsAsOrEarlier() {
    registryServes(capped(">=25.1", ">=25.1, <=26.0", "<=26.0", null));

    var thrown = installOn("26.1");

    assertTrue(thrown.getMessage().contains("only works with ReportPortal 26.0 or earlier,"),
        thrown.getMessage());
  }

  @Test
  void ceilingAboveTheRunningReleaseInstalls() {
    registryServes(capped(">=25.1", ">=25.1, <27.0", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    installsOn("26.4");
  }

  @Test
  void authorRangeThatAlreadyExcludesIsNotBlamedOnTheCeiling() {
    registryServes(
        capped(">=25.1, <26.0", ">=25.1, <26.0", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("26.4");

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("requires '>=25.1, <26.0' and fails <26.0"),
        thrown.getMessage());
    assertFalse(thrown.getMessage().contains("marketplace set this limit"), thrown.getMessage());
    assertFalse(thrown.getMessage().contains("ExtensionPoint"), thrown.getMessage());
  }

  @Test
  void registryWithoutEffectiveRangeIsJudgedByTheAuthorsRangeAndRefuses() {
    registryServes(capped(">=25.1, <26.0", null, null, null));

    var thrown = installOn("26.4");

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("requires '>=25.1, <26.0'"), thrown.getMessage());
  }

  @Test
  void registryWithoutEffectiveRangeIsJudgedByTheAuthorsRangeAndInstalls() {
    registryServes(capped(">=25.1, <26.0", null, null, null));

    installsOn("25.2");
  }

  @Test
  void effectiveRangeWithoutAnAuthorRangeIsStillEnforced() {
    registryServes(capped(null, ">=25.1, <27.0", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("27.1");

    // No author range to be inside of, so the ceiling cannot be shown to be the cause.
    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("requires '>=25.1, <27.0'"), thrown.getMessage());
    assertFalse(thrown.getMessage().contains("marketplace set this limit"), thrown.getMessage());
  }

  @Test
  void effectiveRangeWithoutAnAuthorRangeInstallsInsideIt() {
    registryServes(capped(null, ">=25.1, <27.0", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    installsOn("26.4");
  }

  @Test
  void unreadableEffectiveRangeIsUnknownEvenWhenTheAuthorsRangeReads() {
    registryServes(capped(">=25.1", ">=next", "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("26.4");

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("'>=next'"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void ceilingOverAnEmptyAuthorRangeSaysTheVersionDeclaresNone() {
    // a ceiling over an empty author range, which the registry would not accept today
    registryServes(capped(null, null, "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("26.4");

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    assertTrue(thrown.getMessage().endsWith("jira 1.4.2 doesn't say which versions of"
        + " ReportPortal it works with. To be safe, it wasn't installed."), thrown.getMessage());
    assertFalse(thrown.getMessage().contains("limited"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void ceilingWithoutEffectiveRangeIsUnknown() {
    // a registry that predates ceilings never sends one, so the author's range cannot stand in
    registryServes(capped(">=25.1", null, "<27.0", "RP 27.0 removes ExtensionPoint X"));

    var thrown = installOn("26.4");

    assertEquals(ErrorType.MARKETPLACE_COMPATIBILITY_UNKNOWN, thrown.getErrorType());
    assertTrue(thrown.getMessage().endsWith("the marketplace limited jira 1.4.2 to ReportPortal"
        + " versions below 27.0 but didn't send enough details to check it. To be safe, it wasn't"
        + " installed. Their reason: RP 27.0 removes ExtensionPoint X"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
  }

  @Test
  void narrowerEffectiveRangeWithNoCeilingIsNotBlamedOnOne() {
    // the registry broke its contract: no ceiling, yet effective is narrower than the author's
    registryServes(capped(">=25.1", ">=25.1, <27.0", null, null));

    var thrown = installOn("27.1");

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_INCOMPATIBLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("requires '>=25.1, <27.0' and fails <27.0"),
        thrown.getMessage());
    assertFalse(thrown.getMessage().contains("marketplace set this limit"), thrown.getMessage());
    assertFalse(thrown.getMessage().contains("null"), thrown.getMessage());
  }

  // --- premium and licence ----------------------------------------------------------------------

  @Test
  void premiumWithoutCredentialsIsRefusedBeforeTheRegistryIsAsked() {
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    when(licence.signArtifactToken(PLUGIN_ID)).thenReturn(Optional.empty());

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_LICENCE_NOT_CONFIGURED, thrown.getErrorType());
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void premiumPresentsTheSignedTokenAndPublicPresentsNone() {
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    when(licence.signArtifactToken(PLUGIN_ID)).thenReturn(Optional.of("signed.jwt"));
    publicPluginAt("https://cdn.example/signed");

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);
    verify(client).resolveArtifact(PLUGIN_ID, "1.4.2", "signed.jwt");

    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);
    verify(client).resolveArtifact(PLUGIN_ID, "1.4.2", null);
  }

  @Test
  void licenceRejectionIsMappedAsItsOwnFailure() {
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    when(licence.signArtifactToken(PLUGIN_ID)).thenReturn(Optional.of("signed.jwt"));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any())).thenThrow(
        new LicenceRejectedException(PLUGIN_ID, "1.4.2", 403, LicenceFailure.UNSPECIFIED, null,
            "Invalid license"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_LICENCE_REJECTED, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("Invalid license"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  /**
   * The registry answers an unknown customer, a signature it cannot match, an expired entitlement
   * and one that does not cover this plugin with the same 403. Naming one of the four would send
   * an operator to fix something that is not broken, so the message names all four.
   */
  @Test
  void anUnexplainedLicenceRejectionNamesEveryModeTheRegistryCannotTellApart() {
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    when(licence.signArtifactToken(PLUGIN_ID)).thenReturn(Optional.of("signed.jwt"));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any())).thenThrow(
        new LicenceRejectedException(PLUGIN_ID, "1.4.2", 403, LicenceFailure.UNSPECIFIED,
            "FORBIDDEN", "Invalid license"));

    var message = install().getMessage();

    assertTrue(message.contains("customer id"), message);
    assertTrue(message.contains("public keys"), message);
    assertTrue(message.contains("expired"), message);
    assertTrue(message.contains("cover this plugin"), message);
  }

  /** A reason the registry does give is reported as itself, not flattened back into all four. */
  @Test
  void rejectionTheRegistryDidExplainIsReportedAsWhatItSaid() {
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    when(licence.signArtifactToken(PLUGIN_ID)).thenReturn(Optional.of("signed.jwt"));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any())).thenThrow(
        new LicenceRejectedException(PLUGIN_ID, "1.4.2", 403, LicenceFailure.EXPIRED,
            "LICENSE_EXPIRED", "License entitlement has expired"));

    var message = install().getMessage();

    assertTrue(message.contains("EXPIRED"), message);
    assertFalse(message.contains("customer id"), message);
  }

  /**
   * The whole chain with nothing stubbed in the middle: stored credentials, a real signature, and
   * a token the registry's own verification would accept. Every other premium test here stubs
   * {@link MarketplaceLicence}, which cannot catch an install that presents a token nobody signed.
   */
  @Test
  void premiumInstallPresentsTokenTheRegistryCanVerify() throws Exception {
    var keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    var pkcs8 = keyPair.getPrivate().getEncoded();
    var seed = Base64.getEncoder()
        .encodeToString(Arrays.copyOfRange(pkcs8, pkcs8.length - 32, pkcs8.length));
    var store = new HeldCredentials(new MarketplaceLicenceCredentials("acme-gmbh", seed));
    licence = new Ed25519MarketplaceLicence(store, Duration.ofSeconds(60), Clock.systemUTC());
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/signed");

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    var token = ArgumentCaptor.forClass(String.class);
    verify(client).resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), token.capture());
    var claims = LicenceJwt.verifiedClaims(token.getValue(), keyPair.getPublic());
    assertEquals("acme-gmbh", claims.getClaim("customerId"));
    assertEquals(PLUGIN_ID, claims.getClaim("pluginId"));
  }

  /** The same real chain with nothing stored: refused here, before the registry is asked. */
  @Test
  void premiumInstallWithNoStoredCredentialsIsRefusedByTheRealLicence() {
    licence = new Ed25519MarketplaceLicence(new HeldCredentials(null), Duration.ofSeconds(60),
        Clock.systemUTC());
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_LICENCE_NOT_CONFIGURED, thrown.getErrorType());
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
  }

  /**
   * The same real chain after an admin removed the credentials, and with the real store rather
   * than the stub above: an instance that cannot sign refuses premium installs again, which is the
   * state deleting the credentials exists to reach.
   */
  @Test
  void premiumInstallAfterTheLicenceWasDeletedIsRefusedByTheRealLicence() throws Exception {
    var store = storeHolding("acme-gmbh", seed());
    licence = new Ed25519MarketplaceLicence(store, Duration.ofSeconds(60), Clock.systemUTC());
    registryServes(version("premium", ">=25.1", sha256(JAR), false, null));

    store.clear();
    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_LICENCE_NOT_CONFIGURED, thrown.getErrorType());
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
    verifyNoInteractions(pluginBox);
  }

  private static String seed() throws Exception {
    var pkcs8 = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPrivate().getEncoded();
    return Base64.getEncoder()
        .encodeToString(Arrays.copyOfRange(pkcs8, pkcs8.length - 32, pkcs8.length));
  }

  /** The production store over rows held in a map: encryption and deletion as they really are. */
  private static ServerSettingsMarketplaceLicenceStore storeHolding(String customerId, String key) {
    var rows = new HashMap<String, ServerSettings>();
    var repository = mock(ServerSettingsRepository.class);
    when(repository.findByKey(anyString()))
        .thenAnswer(invocation -> Optional.ofNullable(rows.get(invocation.getArgument(0))));
    when(repository.save(any(ServerSettings.class))).thenAnswer(invocation -> {
      var saved = invocation.getArgument(0, ServerSettings.class);
      rows.put(saved.getKey(), saved);
      return saved;
    });
    org.mockito.Mockito.doAnswer(
            invocation -> rows.remove(invocation.getArgument(0, ServerSettings.class).getKey()))
        .when(repository).delete(any(ServerSettings.class));
    var encryptor = new BasicTextEncryptor();
    encryptor.setPassword("the-instance-secret");
    var store = new ServerSettingsMarketplaceLicenceStore(repository, encryptor);
    store.save(customerId, key);
    return store;
  }

  /** Whatever an admin set, held in memory — the storage round trip has its own test. */
  private record HeldCredentials(MarketplaceLicenceCredentials held)
      implements MarketplaceLicenceStore {

    @Override
    public Optional<String> customerId() {
      return Optional.ofNullable(held).map(MarketplaceLicenceCredentials::customerId);
    }

    @Override
    public Optional<MarketplaceLicenceCredentials> credentials() {
      return Optional.ofNullable(held);
    }

    @Override
    public void save(String customerId, String privateKey) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void clear() {
      throw new UnsupportedOperationException();
    }
  }

  // --- what the operator did --------------------------------------------------------------------

  @Test
  void blockedVersionCarriesTheOperatorReason() {
    registryServes(version("public", ">=25.1", sha256(JAR), true, "CVE-2026-1"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_VERSION_BLOCKED, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("CVE-2026-1"), thrown.getMessage());
    verify(client, never()).resolveArtifact(anyString(), anyString(), any());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void blockedAtTheArtifactRouteCarriesTheOperatorReasonToo() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any())).thenThrow(
        new VersionBlockedException(PLUGIN_ID, "1.4.2", "blocked while we investigate",
            Instant.EPOCH));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_VERSION_BLOCKED, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("blocked while we investigate"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void removedPluginCarriesTheRemovalReason() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(
        new PluginRemovedException(PLUGIN_ID, "superseded by jira-cloud", Instant.EPOCH, "ops"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_REMOVED, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("superseded by jira-cloud"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  // --- who is actually at fault -----------------------------------------------------------------

  @Test
  void anUnknownVersionIsNotFoundRatherThanAnUnreachableRegistry() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(
        new RegistryNotFoundException(PLUGIN_ID, "1.4.2", "NOT_FOUND", "Version not found"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_NOT_FOUND, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("version '1.4.2'"), thrown.getMessage());
    assertTrue(thrown.getMessage().contains(PLUGIN_ID), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void anUnknownPluginIdNamesThePluginRatherThanTheVersion() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(
        new RegistryNotFoundException(PLUGIN_ID, "1.4.2", "NOT_FOUND", "Plugin not found"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_NOT_FOUND, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("plugin '" + PLUGIN_ID + "'"), thrown.getMessage());
    assertFalse(thrown.getMessage().contains("version '1.4.2'"), thrown.getMessage());
  }

  @Test
  void notFoundTheRegistryDidNotAttributeNamesBoth() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(
        new RegistryNotFoundException(PLUGIN_ID, "1.4.2", "NOT_FOUND",
            "Plugin or version not found"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_PLUGIN_NOT_FOUND, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("'jira:1.4.2'"), thrown.getMessage());
  }

  @Test
  void garbledRegistryAnswerIsTheRegistrysFaultNotTheNetworks() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq("1.4.2"), any())).thenThrow(
        new RegistryProtocolException("Unreadable artifact response for 'jira:1.4.2'"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_ERROR, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void cdnThatRefusesTheDownloadIsTheRegistrysFaultNotTheNetworks() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    org.mockito.Mockito.doThrow(new RegistryProtocolException(
            "Marketplace artifact could not be downloaded from 'cdn.example'"))
        .when(fetcher).fetch(anyString(), any());

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_ERROR, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void registryStatusNobodyCanActOnIsReportedAsTheRegistryAnsweringUnusably() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(
        new RegistryResponseException(500, "INTERNAL_ERROR", "boom"));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_ERROR, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void anEmptyRegistryAnswerIsReportedAsTheRegistryAnsweringUnusably() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenReturn(null);

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_ERROR, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  /** A subtype the mapping has never seen; the catch-all must not file it under something else. */
  private static class FutureMarketplaceException extends MarketplaceException {

    FutureMarketplaceException() {
      super("a failure mode added after this mapping was written");
    }
  }

  @Test
  void anUnmappedFailureIsNamedRatherThanSwallowedAsUnreachable() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(new FutureMarketplaceException());

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_ERROR, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("FutureMarketplaceException"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void unreachableRegistryNamesTheHost() {
    when(client.getVersion(PLUGIN_ID, "1.4.2")).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("read timed out")));

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_UNREACHABLE, thrown.getErrorType());
    assertTrue(thrown.getMessage().contains("marketplace.reportportal.io"), thrown.getMessage());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void downloadThatCannotBeCompletedNeverReachesPf4jAndLeavesNoPartialFile() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    org.mockito.Mockito.doThrow(new RegistryUnreachableException("cdn.example",
        new SocketTimeoutException("read timed out"))).when(fetcher).fetch(anyString(), any());
    var target = ArgumentCaptor.forClass(Path.class);

    var thrown = install();

    assertEquals(ErrorType.MARKETPLACE_REGISTRY_UNREACHABLE, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
    // The temp file exists from the moment it is named, so a failed download still leaves one.
    verify(fetcher).fetch(anyString(), target.capture());
    assertTrue(Files.notExists(target.getValue()), "partial artifact left on disk");
  }

  // --- what the loader throws -------------------------------------------------------------------

  @Test
  void pluginBuiltAgainstAnotherReportPortalIsRefusedInPlainWords() {
    // Real case: a 5.7.0 plugin installed into a build that renamed com.epam.ta.reportportal to
    // com.epam.reportportal.base. PF4J resolves it, starts it, and dies instantiating the
    // extension class. NoClassDefFoundError is an Error, so a catch of RuntimeException let it
    // escape and the page showed "Unclassified error [Handler dispatch failed:
    // java.lang.NoClassDefFoundError: com/epam/ta/reportportal/...]".
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    when(pluginBox.uploadPlugin(anyString(), any(InputStream.class)))
        .thenThrow(new NoClassDefFoundError("com/epam/ta/reportportal/exception/ReportPortalException"));

    var thrown = assertThrows(ReportPortalException.class,
        () -> handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));

    assertEquals(ErrorType.PLUGIN_UPLOAD_ERROR, thrown.getErrorType());
    var message = thrown.getMessage();
    assertTrue(message.contains(PLUGIN_ID), message);
    assertTrue(message.contains("1.4.2"), message);
    assertTrue(message.contains("built against a different version of ReportPortal"), message);
    // the class it could not find is what tells an operator which plugin build this is
    assertTrue(message.contains("com/epam/ta/reportportal"), message);
  }

  @Test
  void anOutOfMemoryErrorIsNotReportedAsBadPlugin() {
    // Only LinkageError is a statement about the jar. Everything else in the Error hierarchy is
    // about the JVM, and dressing it up as "this plugin is broken" would send an operator to
    // debug the wrong thing entirely.
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    when(pluginBox.uploadPlugin(anyString(), any(InputStream.class)))
        .thenThrow(new OutOfMemoryError("Java heap space"));

    assertThrows(OutOfMemoryError.class,
        () -> handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user));
  }

  // --- the happy path ---------------------------------------------------------------------------

  @Test
  void happyPathUploadsTheVerifiedBytesOnceAndPersistsRegistryIdAndVersion() {
    registryServes(version("public", ">=25.1, <26.0", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");

    final var result = handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    verify(pluginBox, times(1)).uploadPlugin(anyString(), any(InputStream.class));
    assertArrayEquals(JAR, uploaded);

    var saved = ArgumentCaptor.forClass(IntegrationType.class);
    verify(integrationTypeRepository).save(saved.capture());
    var details = saved.getValue().getDetails().getDetails();
    assertEquals(PLUGIN_ID, details.get("marketplacePluginId"));
    assertEquals("1.4.2", details.get("marketplaceVersion"));

    assertEquals(42L, result.integrationTypeId());
    assertEquals(PLUGIN_ID, result.pluginId());
    assertEquals("1.4.2", result.version());
  }

  @Test
  void happyPathPublishesTheSameEventAnUploadPublishes() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    var uploaded = published(PluginUploadedEvent.class);
    assertEquals(42L, uploaded.getPluginActivityResource().getId());
    assertEquals("jira", uploaded.getPluginActivityResource().getName());
    assertEquals(7L, uploaded.getUserId());
    assertEquals("admin", uploaded.getUserLogin());
  }

  @Test
  void happyPathBroadcastsThePluginStateChangeSoOtherInstancesLoadItImmediately() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    assertEquals("jira", published(PluginStateChangedMessage.class).getPluginId());
  }

  private <T> T published(Class<T> type) {
    var events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeastOnce()).publishEvent(events.capture());
    var matching = events.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
    assertEquals(1, matching.size(), "exactly one " + type.getSimpleName() + " is published");
    return matching.getFirst();
  }

  @Test
  void pf4jIsHandedTheRegistryIdAndVersionAsTheJarFileName() {
    // PF4J derives the file it places in the plugins directory from this name, so both halves and
    // the extension are part of the contract, not a label.
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    var fileName = ArgumentCaptor.forClass(String.class);

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    verify(pluginBox).uploadPlugin(fileName.capture(), any(InputStream.class));
    assertEquals("jira-1.4.2.jar", fileName.getValue());
  }

  @Test
  void theDownloadedFileIsNotLeftBehind() {
    registryServes(version("public", ">=25.1", sha256(JAR), false, null));
    publicPluginAt("https://cdn.example/jira-1.4.2.jar");
    var target = ArgumentCaptor.forClass(Path.class);

    handler().install(PLUGIN_ID, new MarketplaceInstallRQ("1.4.2"), user);

    verify(fetcher).fetch(eq("https://cdn.example/jira-1.4.2.jar"), target.capture());
    assertTrue(Files.notExists(target.getValue()), "temp artifact left on disk");
  }

  // --- what the caller is allowed to ask for ----------------------------------------------------

  @Test
  void versionWithBuildMetadataInstallsAndKeepsThePlusEverywhere() {
    var buildVersion = "1.6.0+build.5";
    when(client.getVersion(PLUGIN_ID, buildVersion))
        .thenReturn(version("public", ">=25.1", sha256(JAR), false, null));
    when(client.resolveArtifact(eq(PLUGIN_ID), eq(buildVersion), any()))
        .thenReturn(new MarketplaceArtifact("https://cdn.example/jira-1.6.0.jar", null));
    var fileName = ArgumentCaptor.forClass(String.class);

    var result = handler().install(PLUGIN_ID, new MarketplaceInstallRQ(buildVersion), user);

    verify(pluginBox).uploadPlugin(fileName.capture(), any(InputStream.class));
    assertEquals("jira-1.6.0+build.5.jar", fileName.getValue());
    assertEquals(buildVersion, result.version());
    var saved = ArgumentCaptor.forClass(IntegrationType.class);
    verify(integrationTypeRepository).save(saved.capture());
    assertEquals(buildVersion, saved.getValue().getDetails().getDetails().get("marketplaceVersion"));
  }

  @Test
  void aPlusInThePluginIdIsStillRefused() {
    var thrown = assertThrows(ReportPortalException.class,
        () -> handler().install("jira+x", new MarketplaceInstallRQ("1.4.2"), user));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, thrown.getErrorType());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void versionThatCouldEscapeThePluginDirectoryIsRefusedBeforeAnyRegistryCall() {
    var thrown = assertThrows(ReportPortalException.class,
        () -> handler().install(PLUGIN_ID, new MarketplaceInstallRQ("../../../etc/passwd"), user));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, thrown.getErrorType());
    verify(client, never()).getVersion(anyString(), anyString());
    verifyNoInteractions(pluginBox);
  }

  @Test
  void registryIdThatCouldEscapeThePluginDirectoryIsRefusedBeforeAnyRegistryCall() {
    var thrown = assertThrows(ReportPortalException.class,
        () -> handler().install("../evil", new MarketplaceInstallRQ("1.4.2"), user));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, thrown.getErrorType());
    verify(client, never()).getVersion(anyString(), anyString());
    verifyNoInteractions(pluginBox);
  }
}
