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

import com.epam.reportportal.base.core.marketplace.EffectiveRange;
import com.epam.reportportal.base.core.marketplace.MarketplaceClient;
import com.epam.reportportal.base.core.marketplace.MarketplaceLicence;
import com.epam.reportportal.base.core.marketplace.MarketplaceRegistryCache;
import com.epam.reportportal.base.core.marketplace.MarketplaceState;
import com.epam.reportportal.base.core.marketplace.PluginVersions;
import com.epam.reportportal.base.core.marketplace.ProductVersion;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.model.marketplace.MarketplaceAuthor;
import com.epam.reportportal.base.model.marketplace.MarketplacePlugin;
import com.epam.reportportal.base.model.marketplace.MarketplaceVersionDetail;
import com.epam.reportportal.base.model.marketplace.MarketplaceVersionSummary;
import com.epam.reportportal.base.model.marketplace.catalogue.AvailablePluginResource;
import com.epam.reportportal.base.model.marketplace.catalogue.InstalledCompatibilityResource;
import com.epam.reportportal.base.model.marketplace.catalogue.InstalledPluginResource;
import com.epam.reportportal.base.model.marketplace.catalogue.InstanceCapabilitiesResource;
import com.epam.reportportal.base.model.marketplace.catalogue.MarketplaceCatalogueResource;
import com.epam.reportportal.base.model.marketplace.catalogue.MarketplaceEntryResource;
import com.epam.reportportal.base.model.marketplace.catalogue.RegistryStatus;
import com.epam.reportportal.base.model.marketplace.catalogue.RegistryStatusResource;
import com.epam.reportportal.base.model.marketplace.catalogue.UpdateAvailableResource;
import com.google.common.base.Ticker;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Merges the registry catalogue with what is installed locally.
 *
 * <p>Every registry read goes through {@link MarketplaceRegistryCache}, which is where the TTLs
 * and the offline rules live.
 */
@Service
public class GetMarketplaceCatalogueHandlerImpl implements GetMarketplaceCatalogueHandler {

  private static final String VERSION_KEY = "version";
  private static final String MARKETPLACE_VERSION_KEY = "marketplaceVersion";
  /** Written by the install path in a later stage; read here whenever it is already there. */
  private static final String MARKETPLACE_PLUGIN_ID_KEY = "marketplacePluginId";
  private static final String PREMIUM = "premium";
  /** The two category vocabularies this endpoint sits between. Only these groups are filterable. */
  private static final Map<IntegrationGroupEnum, String> REGISTRY_CATEGORY_BY_GROUP = Map.of(
      IntegrationGroupEnum.BTS, "bug-tracking",
      IntegrationGroupEnum.NOTIFICATION, "notifications",
      IntegrationGroupEnum.AUTH, "authorization",
      IntegrationGroupEnum.IMPORT, "import",
      IntegrationGroupEnum.OTHER, "other");

  private final MarketplaceRegistryCache registry;
  private final IntegrationTypeRepository integrationTypeRepository;
  private final ProductVersion productVersion;
  private final MarketplaceLicence licence;

  /**
   * Whether a jar may be uploaded by hand on this instance. Switched off by environment, and the
   * page then leaves the control out entirely rather than showing a disabled one — the capability
   * is off, which is not the same as the user lacking permission for it.
   */
  @Value("${rp.plugins.upload.allowed:true}")
  private boolean uploadAllowed;

  /**
   * Creates the handler.
   *
   * @param registry                  cached registry reads
   * @param integrationTypeRepository local integration types
   * @param productVersion            running ReportPortal release
   * @param licence                   premium licence state of this instance
   */
  @Autowired
  public GetMarketplaceCatalogueHandlerImpl(MarketplaceRegistryCache registry,
      IntegrationTypeRepository integrationTypeRepository, ProductVersion productVersion,
      MarketplaceLicence licence) {
    this.registry = registry;
    this.integrationTypeRepository = integrationTypeRepository;
    this.productVersion = productVersion;
    this.licence = licence;
  }

  /**
   * As above, over a cache of its own with the clock it ages against — a test can cross a TTL
   * without sleeping.
   */
  GetMarketplaceCatalogueHandlerImpl(MarketplaceClient client,
      IntegrationTypeRepository integrationTypeRepository, ProductVersion productVersion,
      MarketplaceLicence licence, Duration catalogueTtl, Duration offlineTtl, Duration versionTtl,
      Ticker ticker) {
    this(new MarketplaceRegistryCache(client, catalogueTtl, offlineTtl, versionTtl, ticker),
        integrationTypeRepository, productVersion, licence);
  }

  @Override
  public MarketplaceCatalogueResource getCatalogue(String q, String category) {
    var key = new CatalogueKey(StringUtils.trimToNull(q), StringUtils.trimToNull(category));
    var registryPlugins = registry.catalogue(key.q(), registryCategory(key.category()));
    // Read the DB outside any registry call: the merge needs current local state, and the HTTP
    // exchange must not sit inside a transaction holding a connection.
    var installedTypes = integrationTypeRepository.findAllByOrderByCreationDate();

    // Matching runs over everything installed, not only the rows that survive the filter, so a
    // plugin hidden by the filter can never reappear as something to install.
    Map<Long, MarketplacePlugin> matches = new HashMap<>();
    Set<String> installedRegistryIds = new HashSet<>();
    if (registryPlugins != null) {
      var byRegistryId = index(registryPlugins, MarketplacePlugin::id);
      for (var type : installedTypes) {
        var match = match(type, byRegistryId);
        if (match != null) {
          matches.put(type.getId(), match);
          installedRegistryIds.add(match.id());
        }
      }
    }

    var installed = installedTypes.stream()
        .filter(type -> visible(type, matches.get(type.getId()), key))
        .map(type -> toInstalled(type, matches.get(type.getId()), registryPlugins != null))
        .toList();
    var available = registryPlugins == null ? List.<AvailablePluginResource>of()
        : registryPlugins.stream()
            .filter(plugin -> !installedRegistryIds.contains(plugin.id()))
            .map(this::toAvailable)
            .toList();
    var status = registryPlugins == null ? RegistryStatus.OFFLINE : RegistryStatus.ONLINE;
    return new MarketplaceCatalogueResource(
        new RegistryStatusResource(status, registry.registryHost()),
        new InstanceCapabilitiesResource(uploadAllowed,
            productVersion.isKnown() ? productVersion.value() : null), installed, available);
  }

  private static Map<String, MarketplacePlugin> index(List<MarketplacePlugin> plugins,
      java.util.function.Function<MarketplacePlugin, String> keyOf) {
    Map<String, MarketplacePlugin> index = new HashMap<>();
    for (var plugin : plugins) {
      var key = keyOf.apply(plugin);
      if (StringUtils.isNotBlank(key)) {
        index.putIfAbsent(key, plugin);
      }
    }
    return index;
  }

  /**
   * A registry id persisted at install time is the strong key; otherwise {@code IntegrationType
   * .name} against the registry id, byte for byte. Case-folding would merge {@code github} and
   * {@code GitHub}, which are two different plugins that can both be installed at once.
   *
   * <p>The two identifier spaces are one space by decision. A plugin reaches the marketplace only
   * by going through the publishing workflow, and that pass updates its {@code Plugin-Id} to the
   * registry id — so anything in the catalogue has the two equal, and anything that does not is
   * not in the catalogue to be matched against. A plugin installed before that pass keeps its old
   * {@code Plugin-Id} and stays unmatched until it is reinstalled from the marketplace; that is
   * the accepted cost of not carrying a second identifier
   * (requirements/integration/STAGE0-id-mapping-decision.md).
   *
   * <p>A persisted id that no longer resolves does not fall back to the name. The id is a record
   * of where this plugin actually came from; the name is a guess that a different registry entry
   * happens to share. Falling back would replace strong evidence with weak, and could name that
   * other entry as this plugin's origin and offer its versions as updates. The catalogue is also
   * filtered, so an id can be missing merely because the filter excluded it — and the name of a
   * surviving entry would then match by accident. Not matching says what is true: with the id
   * gone, nothing about this plugin can be verified.
   */
  private MarketplacePlugin match(IntegrationType type, Map<String, MarketplacePlugin> byRegistryId) {
    var persisted = detail(type, MARKETPLACE_PLUGIN_ID_KEY);
    if (persisted != null) {
      return byRegistryId.get(persisted);
    }
    return type.getName() == null ? null : byRegistryId.get(type.getName());
  }

  private boolean visible(IntegrationType type, MarketplacePlugin match, CatalogueKey key) {
    return matchesQuery(type, match, key.q()) && matchesCategory(type, key.category());
  }

  private static boolean matchesQuery(IntegrationType type, MarketplacePlugin match, String q) {
    if (q == null) {
      return true;
    }
    var needle = q.toLowerCase(Locale.ROOT);
    return contains(type.getName(), needle) || (match != null && contains(match.name(), needle));
  }

  private static boolean contains(String value, String lowercaseNeedle) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(lowercaseNeedle);
  }

  private static boolean matchesCategory(IntegrationType type, String category) {
    if (category == null) {
      return true;
    }
    return group(category).map(group -> group == type.getIntegrationGroup()).orElse(false);
  }

  /**
   * The registry's category for a filter value.
   *
   * <p>The vocabulary of this endpoint is the one it answers in: every row it returns carries
   * {@code groupType}, an {@link IntegrationGroupEnum} name, so that is what a caller filtering on
   * the result sends back. The registry speaks its own, and the translation happens here rather
   * than being pushed onto the UI, which would otherwise have had to know both.
   *
   * <p>An unrecognised value is forwarded untouched rather than dropped: a filter nobody
   * understands must narrow to nothing, never silently widen to everything.
   */
  private static String registryCategory(String filter) {
    return group(filter).map(REGISTRY_CATEGORY_BY_GROUP::get).orElse(filter);
  }

  /**
   * The integration group a filter value names — either half of {@link
   * #REGISTRY_CATEGORY_BY_GROUP} is accepted, so a caller written against the registry's names
   * keeps working. An unknown value maps to nothing, so the installed list empties rather than
   * quietly ignoring the filter.
   */
  private static Optional<IntegrationGroupEnum> group(String category) {
    var value = StringUtils.trimToEmpty(category);
    return REGISTRY_CATEGORY_BY_GROUP.entrySet().stream()
        .filter(entry -> entry.getKey().name().equals(value) || entry.getValue().equals(value))
        .map(Map.Entry::getKey)
        .findFirst();
  }

  private InstalledPluginResource toInstalled(IntegrationType type, MarketplacePlugin match,
      boolean registryOnline) {
    var version = detail(type, VERSION_KEY);
    var group = type.getIntegrationGroup() == null ? null : type.getIntegrationGroup().name();
    // the row shows what the jar reports; the registry is asked about the version it published,
    // which install persisted because it can carry build metadata the manifest drops
    var registryVersion = Optional.ofNullable(detail(type, MARKETPLACE_VERSION_KEY))
        .orElse(version);
    return new InstalledPluginResource(type.getId(), type.getName(), version, type.isEnabled(),
        group, entryFor(type, match, registryVersion, registryOnline));
  }

  /**
   * The registry block of an installed row.
   *
   * <p>An unmatched row is normally left with none. The one exception is a plugin that carries a
   * registry id from its own install and is no longer in the catalogue: that is what removal looks
   * like from here, and the page has to be able to say "removed from the marketplace, still
   * running here" rather than show the same blank row an offline registry produces. Only a
   * persisted id is probed — a name is a guess, and probing on a guess would ask the registry
   * about a plugin this instance never got from it.
   */
  private MarketplaceEntryResource entryFor(IntegrationType type, MarketplacePlugin match,
      String installedVersion, boolean registryOnline) {
    if (match != null) {
      return toEntry(match, installedVersion);
    }
    var persisted = detail(type, MARKETPLACE_PLUGIN_ID_KEY);
    if (!registryOnline || persisted == null) {
      return null;
    }
    var plugin = registry.plugin(persisted);
    if (plugin == null || !plugin.removed()) {
      return null;
    }
    // a tombstone is all that is left of this plugin: there is no catalogue entry to read a name,
    // a latest version or a compatibility range from, and a removed plugin is not installable on
    // any release, so the verdict is not withheld here — there is simply nothing to decide
    return new MarketplaceEntryResource(persisted, null, null, null, null, null, null, null, null,
        null, null, null, MarketplaceState.removed(plugin.tombstone()), false, null);
  }

  /**
   * The registry's view of a matched plugin.
   *
   * <p>Advisory and block state are read for the version installed here, never for the latest: this
   * block is what the row's badges are drawn from, and a badge on an installed row is a statement
   * about the code this instance is running. Only installed plugins are looked up. The catalogue
   * lists everything the registry publishes and this data lives on version detail, so populating
   * it per listed plugin would turn one page view into one registry request per catalogue entry —
   * the cache exists to stop exactly that. The bound here is the number of plugins installed on
   * this instance, and every answer is cached.
   */
  private MarketplaceEntryResource toEntry(MarketplacePlugin plugin, String installedVersion) {
    var installed = StringUtils.isBlank(installedVersion) ? null
        : registry.versionDetail(plugin.id(), installedVersion);
    return new MarketplaceEntryResource(plugin.id(), plugin.name(), plugin.description(),
        MarketplaceAuthor.nameOf(plugin.author()), plugin.access(), plugin.tier(),
        plugin.latestVersion(), updateFor(plugin, installedVersion),
        productVersion.verdict(declaredRange(plugin)), declaredRange(plugin),
        MarketplaceState.advisory(installed), MarketplaceState.blocked(installed), null,
        locked(plugin.access()), installedCompatibility(installedVersion, installed));
  }

  /**
   * Whether the installed version runs on this release, judged by the range the registry
   * enforces: the author's range cut by any operator ceiling. Null when nothing was installed to
   * ask about. A failed read still yields a block, with no verdict in it, so the page can tell
   * "unknown" from "not asked".
   */
  private InstalledCompatibilityResource installedCompatibility(String installedVersion,
      MarketplaceVersionDetail installed) {
    if (StringUtils.isBlank(installedVersion)) {
      return null;
    }
    if (installed == null) {
      return new InstalledCompatibilityResource(null, null, null, null, null);
    }
    var range = EffectiveRange.of(installed.effectiveCompatibility(), installed.compatibility(),
        installed.compatibilityCeiling());
    return new InstalledCompatibilityResource(productVersion.verdict(range), range,
        StringUtils.trimToNull(installed.compatibilityCeiling()),
        StringUtils.trimToNull(installed.compatibilityCeilingReason()),
        productVersion.failedBound(range, installed.compatibility() == null ? null
            : installed.compatibility().reportportal(), installed.compatibilityCeiling()));
  }

  /**
   * A registry plugin offered for install. {@code contactUrl} travels with it because a locked
   * premium row offers no install, only an enquiry, and without the URL that action is drawn and
   * does nothing. The verdict travels with it for the same shape of reason: without it the row
   * offers an install this instance cannot complete, and the user learns that from a server error.
   */
  private AvailablePluginResource toAvailable(MarketplacePlugin plugin) {
    return new AvailablePluginResource(plugin.id(), plugin.name(), plugin.latestVersion(),
        plugin.description(), MarketplaceAuthor.nameOf(plugin.author()), plugin.contactUrl(),
        group(plugin.category()).map(Enum::name).orElse(null),
        plugin.access(), plugin.tier(), productVersion.verdict(declaredRange(plugin)),
        declaredRange(plugin), locked(plugin.access()));
  }

  /**
   * The listing's range for the plugin's latest version: already the effective one, the author's
   * range cut by any operator ceiling. Normalised so that "declared nothing" is one value rather
   * than two. The registry omits the field for a version published before it was recorded, and a
   * blank string would otherwise reach the client as a requirement to display.
   */
  private static String declaredRange(MarketplacePlugin plugin) {
    return StringUtils.trimToNull(plugin.compatibility());
  }

  private boolean locked(String access) {
    return PREMIUM.equalsIgnoreCase(access) && !licence.isConfigured();
  }

  /**
   * The newest version above the installed one that runs on this release and is not blocked, or
   * null. The latest version is tried first; only when it is known not to run here is the version
   * list walked, which is one cached request per plugin, since each entry carries its own ranges.
   * When the latest cannot be judged, nothing is offered rather than an older version that the
   * next refresh would replace.
   *
   * <p>Invariant: an update below {@code latestVersion} is only offered when the row's
   * {@code compatible} is not true, or when the latest is blocked — a window of up to a minute,
   * since the registry's listing never names a blocked version as latest.
   */
  private UpdateAvailableResource updateFor(MarketplacePlugin plugin, String installedVersion) {
    var latest = plugin.latestVersion();
    if (StringUtils.isBlank(latest) || StringUtils.isBlank(installedVersion)
        || PluginVersions.compare(latest, installedVersion) <= 0) {
      return null;
    }
    var runs = latestRunsHere(plugin, latest);
    if (runs == null) {
      return null;
    }
    if (runs) {
      return new UpdateAvailableResource(latest);
    }
    return productVersion.isKnown() ? olderUpdate(plugin.id(), latest, installedVersion) : null;
  }

  /**
   * Whether the latest version can be offered: true, false, or null when it cannot be told. The
   * listing range is checked first: it lives 60s against detail's 5m, so a ceiling set a minute
   * ago already shows there. Detail is still read, because the listing omits the range for a
   * version published before the registry recorded it, and only detail says whether the version
   * is blocked. Null covers detail that could not be read, an unreadable listing range, an unknown
   * product version, a detail with no readable effective range (including a listing with no range
   * and a detail with none either), and a listing that says it runs against a detail that says it
   * does not (a ceiling cleared inside detail's cache window): the row says compatible, so an
   * older update would contradict it.
   */
  private Boolean latestRunsHere(MarketplacePlugin plugin, String latest) {
    var listed = declaredRange(plugin);
    if (listed != null) {
      // an unreadable range is unknown, not a no: only a range that reads and fails is a no
      var verdict = productVersion.verdict(listed);
      if (verdict == null) {
        return null;
      }
      if (!verdict) {
        return false;
      }
    }
    var detail = registry.versionDetail(plugin.id(), latest);
    if (detail == null) {
      return null;
    }
    if (detail.blocked()) {
      return false;
    }
    var runs = productVersion.verdict(EffectiveRange.of(detail.effectiveCompatibility(),
        detail.compatibility(), detail.compatibilityCeiling()));
    if (runs == null) {
      return null;
    }
    if (runs) {
      return true;
    }
    return listed != null ? null : false;
  }

  /**
   * The newest offerable version strictly between the installed one and the latest. The walk
   * includes pre-releases, consistent with how the registry picks {@code latestVersion}.
   */
  private UpdateAvailableResource olderUpdate(String pluginId, String latest,
      String installedVersion) {
    var versions = registry.versions(pluginId);
    if (versions == null) {
      return null;
    }
    // the cached history must agree with the listing that sent us here: a row for the latest that
    // runs here means the ceiling was cleared since, and an older update would contradict it.
    // Exact match: compare ignores build metadata, and a +build sibling is a separate version
    var disagrees = versions.stream()
        .filter(Objects::nonNull)
        .filter(summary -> StringUtils.equals(summary.version(), latest))
        .anyMatch(summary -> !summary.blocked() && runsHere(summary));
    if (disagrees) {
      return null;
    }
    return versions.stream()
        .filter(Objects::nonNull)
        .filter(summary -> StringUtils.isNotBlank(summary.version()))
        .filter(summary -> PluginVersions.compare(summary.version(), installedVersion) > 0)
        .filter(summary -> PluginVersions.compare(summary.version(), latest) < 0)
        .filter(summary -> !summary.blocked())
        .filter(this::runsHere)
        .map(MarketplaceVersionSummary::version)
        .max(PluginVersions::compare)
        .map(UpdateAvailableResource::new)
        .orElse(null);
  }

  private boolean runsHere(MarketplaceVersionSummary summary) {
    return productVersion.satisfies(EffectiveRange.of(summary.effectiveCompatibility(),
        summary.compatibility(), summary.compatibilityCeiling()));
  }

  private static String detail(IntegrationType type, String attribute) {
    if (type.getDetails() == null || type.getDetails().getDetails() == null) {
      return null;
    }
    var value = type.getDetails().getDetails().get(attribute);
    return value == null ? null : StringUtils.trimToNull(String.valueOf(value));
  }

  private record CatalogueKey(String q, String category) {

  }
}
