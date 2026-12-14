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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.marketplace.MarketplaceClient;
import com.epam.reportportal.base.core.marketplace.MarketplaceLicence;
import com.epam.reportportal.base.core.marketplace.ProductVersion;
import com.epam.reportportal.base.core.marketplace.exception.PluginRemovedException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryResponseException;
import com.epam.reportportal.base.core.marketplace.exception.RegistryUnreachableException;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import com.epam.reportportal.base.model.marketplace.MarketplaceAdvisory;
import com.epam.reportportal.base.model.marketplace.MarketplaceAuthor;
import com.epam.reportportal.base.model.marketplace.MarketplaceCompatibility;
import com.epam.reportportal.base.model.marketplace.MarketplacePlugin;
import com.epam.reportportal.base.model.marketplace.MarketplacePluginDetail;
import com.epam.reportportal.base.model.marketplace.MarketplaceVersionDetail;
import com.epam.reportportal.base.model.marketplace.MarketplaceVersionSummary;
import com.epam.reportportal.base.model.marketplace.catalogue.InstalledCompatibilityResource;
import com.epam.reportportal.base.model.marketplace.catalogue.InstalledPluginResource;
import com.epam.reportportal.base.model.marketplace.catalogue.MarketplaceCatalogueResource;
import com.epam.reportportal.base.model.marketplace.catalogue.RegistryStatus;
import com.google.common.base.Ticker;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The merge matrix, the derivations and the offline degradation of the catalogue endpoint.
 */
class GetMarketplaceCatalogueHandlerTest {

  private MarketplaceClient client;
  private IntegrationTypeRepository integrationTypeRepository;
  private MarketplaceLicence licence;
  private FakeTicker ticker;
  private GetMarketplaceCatalogueHandlerImpl handler;

  @BeforeEach
  void setUp() {
    client = mock(MarketplaceClient.class);
    integrationTypeRepository = mock(IntegrationTypeRepository.class);
    licence = mock(MarketplaceLicence.class);
    ticker = new FakeTicker();
    when(client.registryHost()).thenReturn("marketplace.reportportal.io");
    when(licence.isConfigured()).thenReturn(false);
    handler = newHandler(new ProductVersion("25.2"));
  }

  private GetMarketplaceCatalogueHandlerImpl newHandler(ProductVersion productVersion) {
    var created = new GetMarketplaceCatalogueHandlerImpl(client, integrationTypeRepository,
        productVersion, licence, Duration.ofSeconds(60), Duration.ofSeconds(30),
        Duration.ofMinutes(5), ticker);
    // A @Value field is null on a hand-built handler; the property's own default is true.
    ReflectionTestUtils.setField(created, "uploadAllowed", true);
    return created;
  }

  /** Guava reads expiry off the ticker, so the TTLs can be crossed without sleeping. */
  private static final class FakeTicker extends Ticker {

    private long nanos;

    @Override
    public long read() {
      return nanos;
    }

    void advance(Duration duration) {
      nanos += duration.toNanos();
    }
  }

  private static IntegrationType installed(long id, String name, IntegrationGroupEnum group,
      String version, String marketplacePluginId) {
    var type = new IntegrationType();
    type.setId(id);
    type.setName(name);
    type.setIntegrationGroup(group);
    type.setEnabled(true);
    var details = new IntegrationTypeDetails();
    Map<String, Object> blob = new HashMap<>();
    if (version != null) {
      blob.put("version", version);
    }
    if (marketplacePluginId != null) {
      blob.put("marketplacePluginId", marketplacePluginId);
    }
    details.setDetails(blob);
    type.setDetails(details);
    return type;
  }

  private static MarketplacePlugin registryPlugin(String id, String name, String latestVersion,
      String category, String access) {
    return new MarketplacePlugin(id, name, latestVersion, name + " description", category, access,
        "official", null, new MarketplaceAuthor(name + " Team", null, null), ">=25.1");
  }

  /** The same entry, but saying what its latest version needs — null for one that declares none. */
  private static MarketplacePlugin registryPluginRequiring(String id, String name,
      String latestVersion, String compatibility) {
    return new MarketplacePlugin(id, name, latestVersion, name + " description", "bug-tracking",
        "public", "official", null, new MarketplaceAuthor(name + " Team", null, null),
        compatibility);
  }

  private static MarketplaceVersionDetail versionDetail(String id, String version, String range,
      boolean blocked) {
    return new MarketplaceVersionDetail(id, id, version, null, null, null, "bug-tracking",
        new MarketplaceCompatibility(range), null, "public", null, "official", blocked, null,
        null, null, "sha", null, null, null, null, null);
  }

  private InstalledPluginResource installedNamed(MarketplaceCatalogueResource catalogue,
      String name) {
    return catalogue.installed().stream().filter(row -> name.equals(row.name())).findFirst()
        .orElseThrow(() -> new AssertionError("no installed row named " + name));
  }

  @Test
  void registryEntryIsMatchedToTheInstalledPluginByItsExactName() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "plugin-bts-jira", IntegrationGroupEnum.BTS, "1.4.1", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("plugin-bts-jira", "Jira", "1.4.1", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertEquals(RegistryStatus.ONLINE, catalogue.registry().status());
    assertEquals("marketplace.reportportal.io", catalogue.registry().host());
    assertEquals(1, catalogue.installed().size());
    var row = catalogue.installed().get(0);
    assertEquals(7L, row.integrationTypeId());
    assertEquals("1.4.1", row.version());
    assertEquals("BTS", row.groupType());
    assertNotNull(row.marketplace());
    assertEquals("plugin-bts-jira", row.marketplace().pluginId());
    // Matched, so it is installed here and must not also be on offer.
    assertTrue(catalogue.available().isEmpty());
  }

  @Test
  void theNameMatchIsCaseSensitiveSoTheTwoGithubPluginsStayApart() {
    // PF4J ids are case-sensitive and registry ids are lower-case by pattern, so an instance
    // still carrying the old `GitHub` must not be handed `github` — they are two different
    // plugins and both can be installed at once.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(1L, "GitHub", IntegrationGroupEnum.BTS, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("github", "GitHub Auth", "2.0.0", "authorization", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertNull(installedNamed(catalogue, "GitHub").marketplace());
    assertEquals(1, catalogue.available().size());
    assertEquals("github", catalogue.available().get(0).id());
  }

  @Test
  void aPluginInstalledBeforeItsIdWasMigratedStaysUnmatched() {
    // The accepted cost of carrying one identifier instead of two: a plugin reaches the
    // catalogue only by going through the publishing workflow, and that pass renames its
    // Plugin-Id to the registry id. One installed before that pass keeps the old name and is not
    // recognised until it is reinstalled from the marketplace — which is what drcrazy asked for
    // on service-marketplace#13, and it is better than guessing.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(9L, "JIRA Cloud", IntegrationGroupEnum.BTS, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("plugin-bts-jira-cloud", "Jira Cloud", "2.0.0", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertNull(installedNamed(catalogue, "JIRA Cloud").marketplace());
    assertEquals(List.of("plugin-bts-jira-cloud"),
        catalogue.available().stream().map(entry -> entry.id()).toList());
  }

  @Test
  void persistedRegistryIdWinsOverTheNameOfAnotherEntry() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(5L, "jira", IntegrationGroupEnum.BTS, "1.0.0", "renamed-jira")));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("renamed-jira", "Jira", "1.0.0", "bug-tracking", "public"),
        registryPlugin("jira", "Old Jira", "1.0.0", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertEquals("renamed-jira", installedNamed(catalogue, "jira").marketplace().pluginId());
    // The entry the name happens to hit is a different plugin and stays on offer.
    assertEquals(List.of("jira"),
        catalogue.available().stream().map(entry -> entry.id()).toList());
  }

  @Test
  void persistedRegistryIdTheRegistryNoLongerKnowsIsNotDowngradedToTheNameGuess() {
    // The persisted id was written by the install path — hard evidence of where this plugin came
    // from. A name match is a guess. When the id no longer resolves we cannot verify
    // anything about this plugin, and saying so beats naming a different registry entry as its
    // origin and offering that entry's versions as updates.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(5L, "jira", IntegrationGroupEnum.BTS, "1.0.0", "renamed-jira")));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Old Jira", "9.9.9", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertNull(installedNamed(catalogue, "jira").marketplace());
    // Unmatched, so the entry the name happened to hit is still just something on offer.
    assertEquals(List.of("jira"),
        catalogue.available().stream().map(entry -> entry.id()).toList());
    verify(client, never()).getVersion(anyString(), anyString());
  }

  @Test
  void unmatchedInstalledPluginIsReturnedWithoutTheMarketplaceBlock() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(3L, "homegrown", IntegrationGroupEnum.OTHER, "0.1.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of());

    var catalogue = handler.getCatalogue(null, null);

    assertEquals(RegistryStatus.ONLINE, catalogue.registry().status());
    assertNull(installedNamed(catalogue, "homegrown").marketplace());
  }

  @Test
  void registryPluginsNotInstalledHereAreOffered() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));

    var catalogue = handler.getCatalogue(null, null);

    assertEquals(1, catalogue.available().size());
    var entry = catalogue.available().get(0);
    assertEquals("slack", entry.id());
    assertEquals("Slack", entry.name());
    assertEquals("2.0.0", entry.latestVersion());
    assertEquals("NOTIFICATION", entry.groupType());
    assertFalse(entry.locked());
  }

  /**
   * A locked premium row offers nothing but "get in touch", and that action opens this URL. Drop
   * it and the button is still drawn and still does nothing.
   */
  @Test
  void anAvailableEntryCarriesTheContactUrlTheDiscoverPremiumActionOpens() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        new MarketplacePlugin("premium-bts", "Premium BTS", "1.0.0", "Tracker", "bug-tracking",
            "premium", "official", "https://reportportal.io/contact",
            new MarketplaceAuthor("Premium BTS" + " Team", null, null), ">=25.1")));

    var entry = handler.getCatalogue(null, null).available().get(0);

    assertTrue(entry.locked());
    assertEquals("https://reportportal.io/contact", entry.contactUrl());
  }

  @Test
  void premiumIsLockedWithoutLicenceCredentialsAndNeverAsksTheRegistry() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(2L, "premium-bts", IntegrationGroupEnum.BTS, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("premium-bts", "Premium BTS", "1.0.0", "bug-tracking", "premium"),
        registryPlugin("premium-auth", "Premium Auth", "1.0.0", "authorization", "premium")));

    var catalogue = handler.getCatalogue(null, null);

    assertTrue(installedNamed(catalogue, "premium-bts").marketplace().locked());
    assertTrue(catalogue.available().get(0).locked());
    verify(client, never()).getPlugin(anyString());
  }

  @Test
  void premiumIsUnlockedOnceLicenceCredentialsExist() {
    when(licence.isConfigured()).thenReturn(true);
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("premium-bts", "Premium BTS", "1.0.0", "bug-tracking", "premium")));

    assertFalse(handler.getCatalogue(null, null).available().get(0).locked());
  }

  @Test
  void updateIsOfferedWhenTheLatestVersionIsNewerCompatibleAndUnblocked() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.9", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.10", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.10"))
        .thenReturn(versionDetail("jira", "1.4.10", ">=25.1, <26.0", false));

    var update = installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable();

    assertNotNull(update);
    assertEquals("1.4.10", update.version());
    // the latest runs here, so the version list is not asked for
    verify(client, never()).listVersions(anyString());
  }

  @Test
  void noUpdateWhenTheLatestVersionIsNotNewer() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
    // Nothing newer to consider, so no update probe is made. The one call is the badge read for
    // the version installed here, which happens to be the latest one.
    verify(client, times(1)).getVersion("jira", "1.4.2");
  }

  @Test
  void noUpdateWhenTheNewerVersionIsIncompatibleWithThisRelease() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "2.0.0", "bug-tracking", "public")));
    when(client.getVersion("jira", "2.0.0"))
        .thenReturn(versionDetail("jira", "2.0.0", ">=27.0", false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void noUpdateWhenThisReleaseIsAboveTheUpperBoundOfTheDeclaredWindow() {
    // 26.0 is past the '<26.0' end of the window, so the jar would not run here.
    handler = newHandler(new ProductVersion("26.0"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.9", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.10", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.10"))
        .thenReturn(versionDetail("jira", "1.4.10", ">=25.1, <26.0", false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void noUpdateWhenTheDeclaredCompatibilityRangeCannotBeRead() {
    // An unreadable claim of compatibility is not a claim of compatibility.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenReturn(versionDetail("jira", "1.4.3", ">=25.x", false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void noUpdateWhenTheNewerVersionDeclaresNoCompatibilityAtAll() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenReturn(versionDetail("jira", "1.4.3", null, false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void anAvailableRowSaysWhetherTheBuildItOffersRunsHere() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("slack", "Slack", "2.0.0", ">=25.1")));

    var row = handler.getCatalogue(null, null).available().get(0);

    assertTrue(row.compatible());
    assertEquals(">=25.1", row.requires());
  }

  /**
   * The row that used to offer a live Install and leave the user to discover the refusal from a
   * server error. The range travels beside the verdict so the row can say what the build wants,
   * not merely that something is wrong with it.
   */
  @Test
  void anAvailableRowWhoseLatestBuildDoesNotRunHereSaysSo() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("slack", "Slack", "2.0.0", ">=27.0")));

    var row = handler.getCatalogue(null, null).available().get(0);

    assertFalse(row.compatible());
    assertEquals(">=27.0", row.requires());
  }

  /**
   * Undecided is its own answer and must not arrive as a refusal. A client reading a missing
   * verdict as "incompatible" would grey out every plugin in the catalogue on an instance that
   * never set {@code rp.product.version} — the one case where nothing is known about anything.
   */
  @Test
  void anUndecidedVerdictIsAbsentRatherThanRefused() {
    handler = newHandler(new ProductVersion(""));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("slack", "Slack", "2.0.0", ">=25.1")));

    assertNull(handler.getCatalogue(null, null).available().get(0).compatible());
  }

  @Test
  void verdictIsWithheldWhenTheRegistryDeclaredNoRangeForTheLatestVersion() {
    // an entry published before the registry recorded the range: nobody answered, so neither does
    // this, and a row must not read that silence as a refusal
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("slack", "Slack", "2.0.0", null)));

    var row = handler.getCatalogue(null, null).available().get(0);

    assertNull(row.compatible());
    assertNull(row.requires());
  }

  /**
   * The state an installed row could not express. {@code updateAvailable} is null whether the
   * instance is current or the newer build simply does not run here, so until the verdict
   * travelled the two were one row on the wire — and the second one read as "you are up to date".
   */
  @Test
  void anInstalledRowTellsUpToDateApartFromAnUpdateItCannotTake() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "2.0.0", ">=27.0")));
    when(client.getVersion("jira", "2.0.0"))
        .thenReturn(versionDetail("jira", "2.0.0", ">=27.0", false));

    var entry = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertNull(entry.updateAvailable());
    assertFalse(entry.compatible());
    assertEquals(">=27.0", entry.requires());
    assertEquals("2.0.0", entry.latestVersion());
  }

  @Test
  void anInstalledRowThatIsGenuinelyCurrentClaimsNoIncompatibility() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "1.4.2", ">=25.1")));

    var entry = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertNull(entry.updateAvailable());
    assertTrue(entry.compatible());
  }

  @Test
  void noUpdateWhenTheNewerVersionIsBlocked() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenReturn(versionDetail("jira", "1.4.3", ">=25.1", true));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void noUpdateWhenTheProductVersionIsUnknown() {
    // Offering an upgrade we cannot check is worse than offering none.
    handler = newHandler(new ProductVersion("  "));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenReturn(versionDetail("jira", "1.4.3", ">=25.1", false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void unreachableRegistryStillAnswersWithTheInstalledListAndNoMarketplaceBlocks() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.1", "plugin-bts-jira")));
    when(client.getCatalogue(null, null)).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    var catalogue = handler.getCatalogue(null, null);

    assertEquals(RegistryStatus.OFFLINE, catalogue.registry().status());
    assertEquals("marketplace.reportportal.io", catalogue.registry().host());
    assertEquals(1, catalogue.installed().size());
    assertNull(catalogue.installed().get(0).marketplace());
    assertTrue(catalogue.available().isEmpty());
  }

  @Test
  void registryServerErrorIsOfflineToo() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null))
        .thenThrow(new RegistryResponseException(500, "INTERNAL_ERROR", "boom"));

    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue(null, null).registry().status());
  }

  @Test
  void deadRegistryIsNotProbedOnEveryPageView() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    handler.getCatalogue(null, null);
    handler.getCatalogue(null, null);
    handler.getCatalogue(null, null);

    verify(client, times(1)).getCatalogue(null, null);
  }

  @Test
  void catalogueIsCachedPerFilterCombination() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(any(), any())).thenReturn(List.of());

    handler.getCatalogue("jira", null);
    handler.getCatalogue("jira", null);
    handler.getCatalogue("slack", null);
    handler.getCatalogue(null, "bug-tracking");

    verify(client, times(1)).getCatalogue(null, "jira");
    verify(client, times(1)).getCatalogue(null, "slack");
    verify(client, times(1)).getCatalogue("bug-tracking", null);
  }

  @Test
  void installedListIsFilteredByTheSameQueryAsTheRegistry() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(
        installed(1L, "jira", IntegrationGroupEnum.BTS, "1.0.0", null),
        installed(2L, "slack", IntegrationGroupEnum.NOTIFICATION, "1.0.0", null)));
    when(client.getCatalogue(null, "jir")).thenReturn(List.of());

    var catalogue = handler.getCatalogue("jir", null);

    assertEquals(List.of("jira"), catalogue.installed().stream().map(row -> row.name()).toList());
  }

  @Test
  void installedListIsFilteredByTheSameCategoryAsTheRegistry() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(
        installed(1L, "jira", IntegrationGroupEnum.BTS, "1.0.0", null),
        installed(2L, "slack", IntegrationGroupEnum.NOTIFICATION, "1.0.0", null)));
    when(client.getCatalogue("notifications", null)).thenReturn(List.of());

    var catalogue = handler.getCatalogue(null, "notifications");

    assertEquals(List.of("slack"), catalogue.installed().stream().map(row -> row.name()).toList());
  }

  @Test
  void theInstanceSaysWhetherJarUploadByHandIsAllowed() {
    // Not a registry fact and not a permission: the capability is switched off by environment,
    // and the page then leaves the control out rather than drawing a disabled one. It is
    // reported separately from the registry because the two fail independently — manual upload
    // is the escape valve precisely when the registry cannot be reached.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of());

    assertTrue(handler.getCatalogue(null, null).instance().uploadAllowed());

    ReflectionTestUtils.setField(handler, "uploadAllowed", false);
    assertFalse(handler.getCatalogue(null, null).instance().uploadAllowed());
  }

  @Test
  void theCategoryFilterSpeaksTheGroupNamesTheRowsCarry() {
    // Every row this endpoint returns carries groupType — an IntegrationGroupEnum name — so that
    // is what a caller filtering on the result sends back. The registry's own vocabulary is a
    // different one, and translating between them is this handler's job, not the UI's. Sending
    // "BTS" straight through emptied both halves of the page: no available group at all, and
    // installed rows stripped of every badge, because their marketplace block went missing too.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(
        installed(1L, "jira", IntegrationGroupEnum.BTS, "1.0.0", null),
        installed(2L, "slack", IntegrationGroupEnum.NOTIFICATION, "1.0.0", null)));
    when(client.getCatalogue("bug-tracking", null)).thenReturn(List.of(
        registryPlugin("azure-devops", "Azure DevOps", "2.1.0", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, "BTS");

    assertEquals(List.of("jira"), catalogue.installed().stream().map(row -> row.name()).toList());
    assertEquals(List.of("Azure DevOps"),
        catalogue.available().stream().map(row -> row.name()).toList());
  }

  @Test
  void categoryNobodyRecognisesNarrowsToNothingRatherThanWidensToEverything() {
    // A filter that is not understood must not quietly become "no filter". It reaches the
    // registry untouched, which knows no such category either, and the page comes back empty.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(1L, "jira", IntegrationGroupEnum.BTS, "1.0.0", null)));
    when(client.getCatalogue("ANALYZER", null)).thenReturn(List.of());

    var catalogue = handler.getCatalogue(null, "ANALYZER");

    assertTrue(catalogue.installed().isEmpty());
    assertTrue(catalogue.available().isEmpty());
  }

  @Test
  void anInstalledRowCarriesTheRegistrysNameAndDescription() {
    // A PF4J plugin is identified by an id like "jira", and without these two fields that id is
    // all the list has to print — while the available half beside it shows "Jira Server".
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(1L, "jira", IntegrationGroupEnum.BTS, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira Server", "1.0.0", "bug-tracking", "public")));

    var entry = handler.getCatalogue(null, null).installed().get(0).marketplace();

    assertEquals("Jira Server", entry.name());
    assertEquals("Jira Server description", entry.description());
  }

  @Test
  void filteredOutInstalledPluginIsStillNotOfferedAsAvailable() {
    // Filtering decides what is shown, never what is installed. The local group and the registry
    // category are two independent declarations and can disagree, so a category filter can hide
    // the installed row while the registry still returns its entry.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(1L, "jira", IntegrationGroupEnum.OTHER, "1.0.0", null)));
    when(client.getCatalogue("bug-tracking", null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.0.0", "bug-tracking", "public")));

    var catalogue = handler.getCatalogue(null, "bug-tracking");

    assertTrue(catalogue.installed().isEmpty());
    // It is installed, so it is not something to install, filter or no filter.
    assertTrue(catalogue.available().isEmpty());
  }

  @Test
  void registryThatAnsweredOneFilterBadlyIsStillAskedAboutAnother() {
    // The registry answered, so it is up; the refusal is about this request, not about the host.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, "jira"))
        .thenThrow(new RegistryResponseException(400, "BAD_REQUEST", "boom"));
    when(client.getCatalogue(null, "slack")).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));

    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue("jira", null).registry().status());
    assertEquals(RegistryStatus.ONLINE, handler.getCatalogue("slack", null).registry().status());
  }

  @Test
  void deadHostIsNotProbedAgainForEveryFilterTheUserTypes() {
    // Each probe of an unreachable host costs the whole request deadline, so keying that verdict
    // by filter lets a user pay it once per keystroke.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(any(), any())).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue("j", null).registry().status());
    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue("ji", null).registry().status());
    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue("jir", null).registry().status());
    assertEquals(RegistryStatus.OFFLINE,
        handler.getCatalogue(null, "bug-tracking").registry().status());

    verify(client, times(1)).getCatalogue(any(), any());
  }

  @Test
  void recoveredRegistryIsProbedAgainOnceTheOfflineVerdictExpires() {
    // A suppression that never lapses is strictly worse than probing: "down" becomes permanent.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null))
        .thenThrow(new RegistryUnreachableException("marketplace.reportportal.io",
            new SocketTimeoutException("Read timed out")))
        .thenReturn(List.of(
            registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));

    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue(null, null).registry().status());
    ticker.advance(Duration.ofSeconds(29));
    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue(null, null).registry().status());
    verify(client, times(1)).getCatalogue(null, null);

    ticker.advance(Duration.ofSeconds(2));

    assertEquals(RegistryStatus.ONLINE, handler.getCatalogue(null, null).registry().status());
    verify(client, times(2)).getCatalogue(null, null);
  }

  @Test
  void cataloguePageIsNotRebuiltFromTheRegistryUntilItsOwnTtlExpires() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of());

    handler.getCatalogue(null, null);
    ticker.advance(Duration.ofSeconds(59));
    handler.getCatalogue(null, null);
    verify(client, times(1)).getCatalogue(null, null);

    ticker.advance(Duration.ofSeconds(2));
    handler.getCatalogue(null, null);

    verify(client, times(2)).getCatalogue(null, null);
  }

  @Test
  void failingVersionDetailIsNotRefetchedOnEveryPageView() {
    // The catalogue is served but the version route is not, so without a negative cache this
    // costs one probe per pending-update plugin per page view.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenThrow(new RegistryResponseException(500, "INTERNAL_ERROR", "boom"));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());

    verify(client, times(1)).getVersion("jira", "1.4.3");
  }

  @Test
  void failingVersionDetailIsRetriedOnceTheNegativeVerdictExpires() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3"))
        .thenThrow(new RegistryResponseException(500, "INTERNAL_ERROR", "boom"))
        .thenReturn(versionDetail("jira", "1.4.3", ">=25.1, <26.0", false));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
    ticker.advance(Duration.ofSeconds(31));

    var update = installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable();

    assertNotNull(update);
    assertEquals("1.4.3", update.version());
  }

  @Test
  void oneUnreachableVersionCallStopsTheRestOfThePageProbingTheSameDeadHost() {
    // Both plugins have a pending update, so both want a version detail. The first call proves
    // the host is unreachable; paying the deadline again for the second is time already known to
    // be wasted, and a page with ten pending updates would pay it ten times.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(
        installed(1L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null),
        installed(2L, "slack", IntegrationGroupEnum.NOTIFICATION, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public"),
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));
    when(client.getVersion("jira", "1.4.3")).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    var catalogue = handler.getCatalogue(null, null);

    assertNull(installedNamed(catalogue, "jira").marketplace().updateAvailable());
    assertNull(installedNamed(catalogue, "slack").marketplace().updateAvailable());
    verify(client, never()).getVersion("slack", "2.0.0");
  }

  @Test
  void anUnreachableVersionRouteMarksTheWholeHostDown() {
    // The host verdict is one verdict wherever it was learned: a version call that times out has
    // already proved the catalogue call for the next filter will time out too.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(any(), any())).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.3", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.3")).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    assertEquals(RegistryStatus.ONLINE, handler.getCatalogue(null, null).registry().status());

    assertEquals(RegistryStatus.OFFLINE, handler.getCatalogue("jira", null).registry().status());
    verify(client, never()).getCatalogue(null, "jira");
  }

  private static MarketplaceVersionDetail advisedVersion(String id, String version,
      MarketplaceAdvisory advisory, boolean blocked, Instant blockedAt, String blockReason) {
    return new MarketplaceVersionDetail(id, id, version, null, null, null, "bug-tracking",
        new MarketplaceCompatibility(">=25.0"), null, "public", null, "official", blocked,
        blockedAt, blockReason, advisory, "sha", null, null, null, null, null);
  }

  @Test
  void theAdvisoryOnTheInstalledVersionIsWhatTheRowCarries() {
    // The badge on an installed row is a statement about the code this instance runs, so it is
    // read for 1.4.1 — what is installed — and not for the latest version nobody is running.
    var attachedAt = Instant.parse("2026-02-01T09:00:00Z");
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.1", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.5.0", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.1")).thenReturn(advisedVersion("jira", "1.4.1",
        new MarketplaceAdvisory("high", "Leaks the API key into the log", attachedAt), false, null,
        null));
    // The latest version is clean; reading it instead would report no advisory at all.
    when(client.getVersion("jira", "1.5.0")).thenReturn(advisedVersion("jira", "1.5.0", null, false,
        null, null));

    var row = installedNamed(handler.getCatalogue(null, null), "jira");

    assertNotNull(row.marketplace().advisory());
    assertEquals("high", row.marketplace().advisory().severity());
    assertEquals("Leaks the API key into the log", row.marketplace().advisory().text());
    assertEquals(attachedAt, row.marketplace().advisory().attachedAt());
    assertNull(row.marketplace().blocked());
    assertNull(row.marketplace().removed());
  }

  @Test
  void theBlockOnTheInstalledVersionIsWhatTheRowCarries() {
    var blockedAt = Instant.parse("2026-02-02T09:00:00Z");
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.1", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.5.0", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.1")).thenReturn(advisedVersion("jira", "1.4.1", null, true,
        blockedAt, "Signed with a revoked key"));
    // The latest version is servable; reading it instead would report no block at all.
    when(client.getVersion("jira", "1.5.0")).thenReturn(advisedVersion("jira", "1.5.0", null, false,
        null, null));

    var row = installedNamed(handler.getCatalogue(null, null), "jira");

    assertNotNull(row.marketplace().blocked());
    assertEquals("1.4.1", row.marketplace().blocked().version());
    assertEquals(blockedAt, row.marketplace().blocked().blockedAt());
    assertEquals("Signed with a revoked key", row.marketplace().blocked().reason());
    assertNull(row.marketplace().advisory());
  }

  @Test
  void anUnblockedVersionCarriesNoBlockEvenWhenTheRegistrySentTheOtherTwoFields() {
    // blockedAt and blockReason merely describe; only 'blocked' decides.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.1", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.1", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.1")).thenReturn(advisedVersion("jira", "1.4.1", null, false,
        Instant.parse("2026-02-02T09:00:00Z"), "lifted"));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira")
        .marketplace().blocked());
  }

  @Test
  void pluginTheRegistryRemovedIsSaidToBeRemovedRatherThanLeftBlank() {
    // Removal is how a plugin leaves the catalogue, so the id no longer matches anything. Leaving
    // the row blank would make it indistinguishable from an offline registry, and the user must be
    // told the difference: this one keeps running here but can never be updated again.
    var removedAt = Instant.parse("2026-01-05T12:00:00Z");
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(9L, "jira", IntegrationGroupEnum.BTS, "1.4.1", "plugin-bts-jira")));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));
    when(client.getPlugin("plugin-bts-jira")).thenThrow(new PluginRemovedException(
        "plugin-bts-jira", "Vendor withdrew it", removedAt, "operator@rp.io"));

    var row = installedNamed(handler.getCatalogue(null, null), "jira");

    assertNotNull(row.marketplace());
    assertEquals("plugin-bts-jira", row.marketplace().pluginId());
    assertNotNull(row.marketplace().removed());
    assertEquals(removedAt, row.marketplace().removed().removed());
    assertEquals("Vendor withdrew it", row.marketplace().removed().removalReason());
    assertEquals("operator@rp.io", row.marketplace().removed().removedBy());
  }

  @Test
  void pluginMissingFromTheCatalogueForAnyOtherReasonIsStillLeftBlank() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(9L, "jira", IntegrationGroupEnum.BTS, "1.4.1", "still-there")));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));
    when(client.getPlugin("still-there")).thenReturn(
        new MarketplacePluginDetail("still-there", "Jira", "1.4.1", null, null, null,
            "bug-tracking", null, null, "public", null, "official", "1.4.1"));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace());
  }

  @Test
  void pluginThatIsOnlyOnOfferCostsNoVersionCall() {
    // The registry publishes hundreds of plugins and this data lives on version detail; asking per
    // listed plugin would turn one page view into one registry request per catalogue entry.
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of());
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public"),
        registryPlugin("teams", "Teams", "3.0.0", "notifications", "public")));

    assertEquals(2, handler.getCatalogue(null, null).available().size());
    verify(client, never()).getVersion(anyString(), anyString());
    verify(client, never()).getPlugin(anyString());
  }

  private static MarketplaceVersionDetail ceilinged(String id, String version, String declared,
      String effective, String ceiling, String reason) {
    return new MarketplaceVersionDetail(id, id, version, null, null, null, "bug-tracking",
        declared == null ? null : new MarketplaceCompatibility(declared), null, "public", null,
        "official", false, null, null, null, "sha", null, null,
        effective == null ? null : new MarketplaceCompatibility(effective), ceiling, reason);
  }

  /** Jira 1.4.2 installed on a 26.1 instance, whose registry detail for 1.4.2 is {@code detail}. */
  private InstalledCompatibilityResource installedCompatibilityOf(MarketplaceVersionDetail detail) {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.2")).thenReturn(detail);
    return installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility();
  }

  @Test
  void theRegistryIsAskedAboutTheVersionInstallPersistedNotTheManifestOne() {
    handler = newHandler(new ProductVersion("26.1"));
    var type = installed(7L, "jira", IntegrationGroupEnum.BTS, "1.6.0", null);
    type.getDetails().getDetails().put("marketplaceVersion", "1.6.0+build.5");
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(type));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.6.0+build.5", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.6.0+build.5")).thenReturn(
        ceilinged("jira", "1.6.0+build.5", ">=25.1", ">=25.1, <26.0", "<26.0", "r"));

    var row = installedNamed(handler.getCatalogue(null, null), "jira");

    assertEquals("1.6.0", row.version());
    assertFalse(row.marketplace().installedCompatibility().compatible());
    assertEquals("<26.0", row.marketplace().installedCompatibility().ceiling());
    verify(client, never()).getVersion("jira", "1.6.0");
  }

  @Test
  void aBlankMarketplaceVersionFallsBackToTheManifestVersion() {
    handler = newHandler(new ProductVersion("26.1"));
    var type = installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null);
    type.getDetails().getDetails().put("marketplaceVersion", "  ");
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(List.of(type));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.2"))
        .thenReturn(ceilinged("jira", "1.4.2", ">=25.1", ">=25.1", null, null));

    assertTrue(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility().compatible());
  }

  @Test
  void anInstalledVersionWithNoCeilingRunsHereAndSaysNothingAboutOne() {
    var block = installedCompatibilityOf(
        ceilinged("jira", "1.4.2", ">=25.1", ">=25.1", null, null));

    assertTrue(block.compatible());
    assertEquals(">=25.1", block.requires());
    assertNull(block.ceiling());
    assertNull(block.ceilingReason());
  }

  @Test
  void aCeilingBelowThisReleaseMakesTheInstalledVersionIncompatibleAndSaysWhy() {
    var block = installedCompatibilityOf(ceilinged("jira", "1.4.2", ">=25.1", ">=25.1, <26.0",
        "<26.0", "Breaks the launch view on 26.0"));

    assertFalse(block.compatible());
    assertEquals(">=25.1, <26.0", block.requires());
    assertEquals("<26.0", block.ceiling());
    assertEquals("Breaks the launch view on 26.0", block.ceilingReason());
    assertEquals("ceiling", block.failedBound());
  }

  @Test
  void aCeilingThatLeavesThisReleaseInsideStillCarriesItsReason() {
    var block = installedCompatibilityOf(ceilinged("jira", "1.4.2", ">=25.1", ">=25.1, <27.0",
        "<27.0", "Untested on 27"));

    assertTrue(block.compatible());
    assertEquals("Untested on 27", block.ceilingReason());
    assertNull(block.failedBound());
  }

  @Test
  void aRegistryThatSendsNoEffectiveRangeIsJudgedByTheDeclaredOne() {
    var block = installedCompatibilityOf(ceilinged("jira", "1.4.2", "<26.0", null, null, null));

    assertFalse(block.compatible());
    assertEquals("<26.0", block.requires());
    assertEquals("upper", block.failedBound(), "the release moved past what the author declared");
  }

  @Test
  void noRangeAtAllIsUnknownRatherThanIncompatible() {
    var block = installedCompatibilityOf(ceilinged("jira", "1.4.2", null, null, null, null));

    assertNull(block.compatible());
    assertNull(block.requires());
  }

  @Test
  void aRangeThatCannotBeReadIsUnknownRatherThanIncompatible() {
    var block = installedCompatibilityOf(
        ceilinged("jira", "1.4.2", ">=25.1", "garbage", null, null));

    assertNull(block.compatible());
    assertEquals("garbage", block.requires());
  }

  @Test
  void aCeilingWithNoEffectiveRangeIsUnknownRatherThanTheDeclaredRange() {
    var block = installedCompatibilityOf(
        ceilinged("jira", "1.4.2", ">=25.1", null, "<26.0", "r"));

    assertNull(block.compatible());
    assertNull(block.requires());
    assertEquals("<26.0", block.ceiling());
  }

  @Test
  void anInstanceThatCannotNameItsReleaseDecidesNothingAboutTheInstalledVersion() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.2")).thenReturn(
        ceilinged("jira", "1.4.2", ">=25.1", ">=25.1, <26.0", "<26.0", "r"));
    handler = newHandler(new ProductVersion(" "));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility().compatible());
  }

  @Test
  void anOfflineRegistryCarriesNoInstalledVerdict() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenThrow(new RegistryUnreachableException(
        "marketplace.reportportal.io", new SocketTimeoutException("Read timed out")));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace());
  }

  @Test
  void aFailedVersionReadLeavesTheVerdictUnknownAndIsNotRetriedWithinTheOfflineWindow() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.2"))
        .thenThrow(new RegistryResponseException(500, "INTERNAL_ERROR", "boom"));

    var block = installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility();
    ticker.advance(Duration.ofSeconds(10));
    handler.getCatalogue(null, null);

    assertNotNull(block);
    assertNull(block.compatible());
    assertNull(block.requires());
    verify(client, times(1)).getVersion("jira", "1.4.2");
  }

  @Test
  void aCeilingTheOperatorClearedStopsWarningOnceTheVersionCacheExpires() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.2"))
        .thenReturn(ceilinged("jira", "1.4.2", ">=25.1", ">=25.1, <26.0", "<26.0", "r"))
        .thenReturn(ceilinged("jira", "1.4.2", ">=25.1", ">=25.1", null, null));
    handler = newHandler(new ProductVersion("26.1"));

    var before = installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility();
    ticker.advance(Duration.ofMinutes(6));
    var after = installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility();

    assertFalse(before.compatible());
    assertTrue(after.compatible());
    assertNull(after.ceiling());
  }

  @Test
  void aRowNotFromTheMarketplaceHasNoInstalledVerdict() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "custom", IntegrationGroupEnum.OTHER, "1.0.0", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));

    assertNull(installedNamed(handler.getCatalogue(null, null), "custom").marketplace());
  }

  @Test
  void aRemovedPluginHasNoInstalledVerdict() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(9L, "jira", IntegrationGroupEnum.BTS, "1.4.1", "plugin-bts-jira")));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("slack", "Slack", "2.0.0", "notifications", "public")));
    when(client.getPlugin("plugin-bts-jira")).thenThrow(new PluginRemovedException(
        "plugin-bts-jira", "Vendor withdrew it", Instant.parse("2026-01-05T12:00:00Z"), "op"));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility());
  }

  @Test
  void aRowWithNoRecordedVersionHasNoInstalledVerdictAndCostsNoVersionCall() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, null, null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.2", "bug-tracking", "public")));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .installedCompatibility());
    verify(client, never()).getVersion(anyString(), anyString());
  }

  @Test
  void noUpdateWhenTheOperatorCeilingExcludesThisReleaseFromTheNewerVersion() {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.5.0", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.5.0")).thenReturn(
        ceilinged("jira", "1.5.0", ">=25.1", "<26.0", "<26.0", "r"));

    assertNull(installedNamed(handler.getCatalogue(null, null), "jira").marketplace()
        .updateAvailable());
  }

  @Test
  void anInstalledVersionIsAskedForOnceAcrossPageViews() {
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.1", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPlugin("jira", "Jira", "1.4.1", "bug-tracking", "public")));
    when(client.getVersion("jira", "1.4.1")).thenReturn(advisedVersion("jira", "1.4.1", null, false,
        null, null));

    handler.getCatalogue(null, null);
    handler.getCatalogue(null, null);

    verify(client, times(1)).getVersion("jira", "1.4.1");
  }

  @Test
  void aCeilingTheListingAlreadyShowsWithholdsTheUpdateAStaleDetailWouldOffer() {
    // the listing lives 60s and detail 5m: right after a ceiling is set only the listing knows
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "1.5.0", ">=25.1, <26.0")));
    when(client.getVersion("jira", "1.5.0")).thenReturn(
        ceilinged("jira", "1.5.0", ">=25.1", ">=25.1", null, null));

    var entry = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertFalse(entry.compatible());
    assertNull(entry.updateAvailable());
  }

  private static MarketplaceVersionSummary summary(String version, String declared,
      String effective, String ceiling, boolean blocked) {
    return new MarketplaceVersionSummary(version, Instant.EPOCH, blocked, null, null,
        declared == null ? null : new MarketplaceCompatibility(declared), null,
        effective == null ? null : new MarketplaceCompatibility(effective), ceiling, null);
  }

  /** Jira 1.4.2 on a 26.1 instance, whose latest 1.6.0 is capped below 26.0. */
  private MarketplaceCatalogueResource cappedLatestWithHistory(
      MarketplaceVersionSummary... older) {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "1.6.0", ">=25.1, <26.0")));
    var history = new ArrayList<MarketplaceVersionSummary>();
    history.add(summary("1.6.0", ">=25.1", ">=25.1, <26.0", "<26.0", false));
    history.addAll(List.of(older));
    history.add(summary("1.4.2", ">=25.1", ">=25.1", null, false));
    history.add(summary("1.3.0", ">=25.1", ">=25.1", null, false));
    when(client.listVersions("jira")).thenReturn(history);
    return handler.getCatalogue(null, null);
  }

  @Test
  void anOlderUpdateIsOfferedWhenTheLatestIsCappedBelowThisRelease() {
    var catalogue = cappedLatestWithHistory(
        summary("1.5.0", ">=25.1", ">=25.1", null, false),
        summary("1.4.5", ">=25.1", ">=25.1", null, false));
    handler.getCatalogue(null, null); // a second read, to assert the versions list is cached

    var entry = installedNamed(catalogue, "jira").marketplace();
    assertEquals("1.5.0", entry.updateAvailable().version());
    assertFalse(entry.compatible());
    // one cached list read; per-version detail is still only the installed version's
    verify(client, times(1)).listVersions("jira");
    verify(client, times(1)).getVersion("jira", "1.4.2");
    verify(client, never()).getVersion("jira", "1.5.0");
  }

  @Test
  void noUpdateWhenNothingNewerThanTheInstalledVersionRunsHere() {
    var catalogue = cappedLatestWithHistory(
        summary("1.5.0", ">=27.0", ">=27.0", null, false),
        summary("1.4.5", ">=25.1", ">=25.1, <26.0", "<26.0", false));

    assertNull(installedNamed(catalogue, "jira").marketplace().updateAvailable());
  }

  @Test
  void aBlockedOlderVersionIsSkippedForTheNextOneDown() {
    var catalogue = cappedLatestWithHistory(
        summary("1.5.1", ">=25.1", ">=25.1", null, true),
        summary("1.5.0", ">=25.1", ">=25.1", null, false));

    assertEquals("1.5.0",
        installedNamed(catalogue, "jira").marketplace().updateAvailable().version());
  }

  @Test
  void anOlderVersionWithACeilingButNoEffectiveRangeIsNotOffered() {
    var catalogue = cappedLatestWithHistory(
        summary("1.5.0", ">=25.1", null, "<27.0", false),
        summary("1.4.5", ">=25.1", ">=25.1", null, false));

    assertEquals("1.4.5",
        installedNamed(catalogue, "jira").marketplace().updateAvailable().version());
  }

  @Test
  void aClearedCeilingNeverLeavesACompatibleRowOfferingAnOlderUpdate() {
    // listing refreshes in 60s, detail and versions in 5m: a stale detail still shows the cap
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null))
        .thenReturn(List.of(registryPluginRequiring("jira", "Jira", "1.6.0", ">=25.1, <26.0")))
        .thenReturn(List.of(registryPluginRequiring("jira", "Jira", "1.6.0", ">=25.1")));
    when(client.getVersion("jira", "1.6.0")).thenReturn(
        ceilinged("jira", "1.6.0", ">=25.1", ">=25.1, <26.0", "<26.0", "r"));
    when(client.listVersions("jira")).thenReturn(List.of(
        summary("1.6.0", ">=25.1", ">=25.1, <26.0", "<26.0", false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false),
        summary("1.4.2", ">=25.1", ">=25.1", null, false)));

    var capped = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();
    assertFalse(capped.compatible());
    assertEquals("1.5.0", capped.updateAvailable().version());

    ticker.advance(Duration.ofSeconds(61));
    var cleared = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertTrue(cleared.compatible());
    assertNull(cleared.updateAvailable());
    verify(client, times(1)).getVersion("jira", "1.6.0");
  }

  @Test
  void anUnreadableLatestOffersNothingRatherThanAnOlderVersionThatFlipsToTheLatest() {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null))
        .thenReturn(List.of(registryPluginRequiring("jira", "Jira", "1.6.0", ">=25.1")));
    when(client.getVersion("jira", "1.6.0"))
        .thenThrow(new RegistryResponseException(500, "INTERNAL", "boom"))
        .thenReturn(ceilinged("jira", "1.6.0", ">=25.1", ">=25.1", null, null));
    when(client.listVersions("jira")).thenReturn(List.of(
        summary("1.6.0", ">=25.1", ">=25.1", null, false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false)));

    var failed = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();
    assertNull(failed.updateAvailable());

    ticker.advance(Duration.ofSeconds(31));
    var recovered = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertEquals("1.6.0", recovered.updateAvailable().version());
    verify(client, never()).listVersions("jira");
  }

  @Test
  void aPreReleaseBelowTheCappedLatestIsOfferedLikeTheRegistryPicksLatest() {
    // intended: the walk includes pre-releases, as the registry's latestVersion does
    var catalogue = cappedLatestWithHistory(
        summary("1.6.0-rc.1", ">=25.1", ">=25.1", null, false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false));

    assertEquals("1.6.0-rc.1",
        installedNamed(catalogue, "jira").marketplace().updateAvailable().version());
  }

  private MarketplaceCatalogueResource latestUndecidableWithCompatibleHistory(String listedRange,
      MarketplaceVersionDetail latestDetail) {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(
        List.of(registryPluginRequiring("jira", "Jira", "1.6.0", listedRange)));
    when(client.getVersion("jira", "1.6.0")).thenReturn(latestDetail);
    when(client.listVersions("jira")).thenReturn(List.of(
        summary("1.6.0", ">=25.1", null, "<26.0", false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false),
        summary("1.4.2", ">=25.1", ">=25.1", null, false)));
    return handler.getCatalogue(null, null);
  }

  @Test
  void anUnreadableListingRangeOffersNothingRatherThanWalkingDown() {
    var catalogue = latestUndecidableWithCompatibleHistory(">=next",
        ceilinged("jira", "1.6.0", ">=25.1", ">=25.1", null, null));

    assertNull(installedNamed(catalogue, "jira").marketplace().updateAvailable());
    verify(client, never()).listVersions("jira");
  }

  @Test
  void aCeilingWithNoEffectiveRangeAndNoListingRangeOffersNothingRatherThanWalkingDown() {
    var catalogue = latestUndecidableWithCompatibleHistory(null,
        ceilinged("jira", "1.6.0", ">=25.1", null, "<26.0", "r"));

    assertNull(installedNamed(catalogue, "jira").marketplace().updateAvailable());
    verify(client, never()).listVersions("jira");
  }

  @Test
  void aHistoryThatClearsTheListedCeilingOffersNothingRatherThanAnOlderVersion() {
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "1.6.0", ">=25.1, <26.0")));
    when(client.listVersions("jira")).thenReturn(List.of(
        summary("1.6.0", ">=25.1", ">=25.1", null, false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false),
        summary("1.4.2", ">=25.1", ">=25.1", null, false)));

    var entry = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertNull(entry.updateAvailable());
  }

  @Test
  void aCompatibleBuildSiblingOfTheCappedLatestStillLetsAnOlderUpdateBeOffered() {
    // semver ignores build metadata, so only the latest's own row may contradict the listing
    handler = newHandler(new ProductVersion("26.1"));
    when(integrationTypeRepository.findAllByOrderByCreationDate()).thenReturn(
        List.of(installed(7L, "jira", IntegrationGroupEnum.BTS, "1.4.2", null)));
    when(client.getCatalogue(null, null)).thenReturn(List.of(
        registryPluginRequiring("jira", "Jira", "1.6.0+build.2", ">=25.1, <26.0")));
    when(client.listVersions("jira")).thenReturn(List.of(
        summary("1.6.0+build.2", ">=25.1", ">=25.1, <26.0", "<26.0", false),
        summary("1.6.0+build.1", ">=25.1", ">=25.1", null, false),
        summary("1.5.0", ">=25.1", ">=25.1", null, false),
        summary("1.4.2", ">=25.1", ">=25.1", null, false)));

    var entry = installedNamed(handler.getCatalogue(null, null), "jira").marketplace();

    assertEquals("1.5.0", entry.updateAvailable().version());
  }

  @Test
  void aVersionWithBuildMetadataIsOfferedBecauseInstallAcceptsIt() {
    var catalogue = cappedLatestWithHistory(
        summary("1.5.0+build.5", ">=25.1", ">=25.1", null, false),
        summary("1.4.5", ">=25.1", ">=25.1", null, false));

    assertEquals("1.5.0+build.5",
        installedNamed(catalogue, "jira").marketplace().updateAvailable().version());
  }
}
