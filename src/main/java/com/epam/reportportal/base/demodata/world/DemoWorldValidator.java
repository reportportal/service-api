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

package com.epam.reportportal.base.demodata.world;

import com.epam.reportportal.base.core.tms.dto.TmsMilestoneStatus;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneType;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoIssue;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoLogEntry;
import com.epam.reportportal.base.demodata.world.model.DemoManifest;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.widget.WidgetType;
import com.epam.reportportal.base.reporting.ValidationConstraints;
import com.epam.reportportal.base.ws.converter.converters.AttributeConverter;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.Resource;

/**
 * Checks a demo world before anything is written from it:
 * <ul>
 *   <li>every file of the manifest exists, its sha256 matches and the total size matches;</li>
 *   <li>the counts of the manifest match the files;</li>
 *   <li>references resolve: item {@code parent} and {@code retryOf} (to an earlier item), defect sub-types, tickets,
 *   attachments, {@code ${case:KEY}} placeholders, and the TMS and dashboard references;</li>
 *   <li>each launch has exactly one {@code build} attribute and (name, build) is unique in its pack, since the marker
 *   uuid is derived from them;</li>
 *   <li>no item starts before its parent (or, for a root item, before its launch) and nothing ends before it
 *   starts;</li>
 *   <li>each TMS run has exactly one start form;</li>
 *   <li>launch modes and item statuses are known, and no item asks for an immediate analysis;</li>
 *   <li>no text relies on the server's silent trimming or cutting: launch name and description, item name,
 *   description and test case id, attribute keys and values, issue comments;</li>
 *   <li>defect sub-types, pattern rules and tickets fit the limits of their request objects and columns;</li>
 *   <li>filters, dashboards and widgets fit the request limits (names, descriptions with the marker, condition
 *   count), widget types are known and widget fields resolve against the pack's sub-types.</li>
 * </ul>
 * Launch files are read one at a time. The validator never throws: an unreadable or malformed file is reported as a
 * problem.
 */
public final class DemoWorldValidator {

  /**
   * Defect types every project has.
   */
  public static final Set<String> BUILT_IN_ISSUE_TYPES = Set.of("pb001", "ab001", "si001", "nd001", "ti001",
      "NOT_ISSUE");

  /**
   * Item attributes that make the server analyse an item as soon as it is finished; the generator never runs an
   * analysis implicitly.
   */
  public static final Set<String> IMMEDIATE_ANALYSIS = Set.of("immediateAutoAnalysis", "immediatePatternAnalysis");

  /**
   * Longest item description {@code TestItemBuilder} keeps; it cuts longer ones silently.
   */
  public static final int MAX_ITEM_DESCRIPTION_LENGTH = 2048;

  /**
   * Longest test case id {@code TestCaseIdEntry} keeps; it replaces the rest with a hash.
   */
  public static final int MAX_TEST_CASE_ID_LENGTH = 1024;

  private static final int MIN_SUBTYPE_LONG_NAME =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MIN_SUBTYPE_LONG_NAME;
  private static final int MAX_SUBTYPE_LONG_NAME =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_SUBTYPE_LONG_NAME;
  private static final int MIN_SUBTYPE_SHORT_NAME =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MIN_SUBTYPE_SHORT_NAME;
  private static final int MAX_SUBTYPE_SHORT_NAME =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_SUBTYPE_SHORT_NAME;
  private static final String HEX_COLOR_REGEXP =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.HEX_COLOR_REGEXP;
  private static final int MIN_ENTITY_NAME_LENGTH =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MIN_NAME_LENGTH;
  private static final int MAX_FILTER_NAME_LENGTH =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_USER_FILTER_NAME_LENGTH;
  private static final int MAX_DASHBOARD_NAME_LENGTH =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_DASHBOARD_NAME_LENGTH;
  private static final int MAX_WIDGET_NAME_LENGTH =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_WIDGET_NAME_LENGTH;
  private static final int MAX_ENTITY_DESCRIPTION =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_ENTITY_DESCRIPTION;
  private static final int MAX_FILTER_CONDITIONS =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_NUMBER_OF_FILTER_ENTITIES;
  private static final int MAX_PATTERN_NAME_LENGTH =
      com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_ANALYSIS_PATTERN_NAME_LENGTH;
  /**
   * The rules of a project's name and slug in the organization projects API ({@code ProjectBase}).
   */
  private static final Pattern PROJECT_NAME = Pattern.compile("[A-Za-z0-9.'_\\- ]{3,60}");
  private static final Pattern PROJECT_SLUG = Pattern.compile("(?=.{3,60}$)[a-z0-9]+(?:-[a-z0-9]+)*");
  /**
   * The {@code name} columns of the TMS folder, case, milestone and plan tables.
   */
  private static final int MAX_TMS_NAME_LENGTH = 255;
  private static final int MAX_TICKET_KEY_LENGTH = 64;
  private static final int MAX_EXECUTION_COMMENT_LENGTH =
      ValidationConstraints.MAX_TMS_TEST_CASE_EXECUTION_COMMENT_LENGTH;
  private static final Set<String> RUN_KINDS = Set.of("manual", "sync");
  private static final Set<String> RESULT_STATUSES = Set.of("PASSED", "FAILED", "SKIPPED");
  private static final int MAX_TICKET_URL_LENGTH = 256;
  private static final Set<String> LAUNCH_MODES = Set.of("DEFAULT", "DEBUG");
  private static final String ATTACHMENTS = "attachments/";
  private static final String CASE_REF_PREFIX = "case:";
  private static final String ATTRIBUTE = ": attribute ";
  private static final int BUFFER = 8192;

  private DemoWorldValidator() {
  }

  /**
   * @param reader the world to check
   * @return the problems found, empty when the world is valid
   */
  public static List<String> validate(DemoWorldReader reader) {
    List<String> problems = new ArrayList<>();
    DemoManifest manifest;
    try {
      manifest = reader.manifest();
    } catch (RuntimeException e) {
      problems.add(describe(e));
      return problems;
    }
    if (manifest.files() == null) {
      problems.add("manifest lists no files");
      return problems;
    }
    Map<String, Long> sizes = checkFiles(reader, manifest, problems);
    try {
      checkWorld(reader, manifest, sizes, problems);
    } catch (RuntimeException e) {
      problems.add("unreadable world: " + describe(e));
    }
    return problems;
  }

  private static void checkWorld(DemoWorldReader reader, DemoManifest manifest, Map<String, Long> sizes,
      List<String> problems) {
    Set<String> files = manifest.files().keySet();
    DemoOrg org = reader.org();
    List<DemoTicket> tickets = reader.tickets();
    reader.calendar();
    Set<String> ticketKeys = tickets.stream().map(DemoTicket::key).collect(Collectors.toSet());
    checkTickets(tickets, problems);
    DemoManifest.Counts counts = manifest.counts();
    if (counts == null) {
      problems.add("manifest has no counts");
      return;
    }
    compare(problems, "projects", counts.projects(), org.projects().size());
    compare(problems, "tickets", counts.tickets(), tickets.size());
    List<String> attachments = files.stream().filter(f -> f.startsWith(ATTACHMENTS)).toList();
    compare(problems, "attachment files", counts.attachmentFiles(), attachments.size());
    compare(problems, "attachment bytes", counts.attachmentBytes(),
        attachments.stream().mapToLong(f -> sizes.getOrDefault(f, 0L)).sum());
    // A pack that is not in the export is allowed: the world then leaves that project empty and says so.
    org.projects().stream().filter(p -> p.pack() == null || p.pack().isBlank())
        .forEach(p -> problems.add("org.json project " + p.slug() + ": no pack"));
    org.projects().forEach(p -> checkProject(p, problems));
    checkRequiredFiles(reader.packs(), files, problems);
    String casePrefix = org.markers() == null ? null : org.markers().caseExternalIdPrefix();
    if (casePrefix == null || casePrefix.isBlank()) {
      problems.add("org.json: no caseExternalIdPrefix marker");
      casePrefix = "";
    }
    Map<String, Map<String, Long>> packCounts = counts.packs() == null ? Map.of() : counts.packs();
    String marker = org.markers() == null ? null : org.markers().dashboardsAndFilters();
    if (marker == null || marker.isBlank()) {
      problems.add("org.json: no dashboardsAndFilters marker");
      marker = "";
    }
    for (String name : reader.packs()) {
      try {
        DemoPack pack = reader.pack(name);
        Map<String, Long> actual = checkPack(reader, pack, files, ticketKeys, casePrefix, marker, problems);
        Map<String, Long> claimed = packCounts.getOrDefault(name, Map.of());
        actual.forEach((key, value) -> compare(problems, name + " " + key, claimed.get(key), value));
      } catch (RuntimeException e) {
        problems.add("pack " + name + ": " + describe(e));
      }
    }
    if (!packCounts.keySet().equals(Set.copyOf(reader.packs()))) {
      problems.add("manifest packs " + reader.packs() + " differ from the counted packs " + packCounts.keySet());
    }
  }

  /**
   * Ticket columns: {@code ticket_id} VARCHAR(64); {@code url}, {@code bts_url}, {@code bts_project} VARCHAR(256). The
   * tracker fields are optional until the kit exports them.
   */
  private static void checkTickets(List<DemoTicket> tickets, List<String> problems) {
    for (DemoTicket ticket : tickets) {
      String where = "tickets.json " + ticket.key();
      length(problems, where, "key", ticket.key(), 1, MAX_TICKET_KEY_LENGTH);
      length(problems, where, "url", ticket.url(), 1, MAX_TICKET_URL_LENGTH);
      if (ticket.url() != null && !ticket.url().matches("https?://[^/]+(/.*)?")) {
        problems.add(where + ": url is not an http(s) URL");
      }
      if (ticket.btsUrl() != null) {
        length(problems, where, "btsUrl", ticket.btsUrl(), 1, MAX_TICKET_URL_LENGTH);
      }
      if (ticket.btsProject() != null) {
        length(problems, where, "btsProject", ticket.btsProject(), 1, MAX_TICKET_URL_LENGTH);
      }
    }
  }

  /**
   * The files the reader always opens must be listed in the manifest, so that their checksums are checked.
   */
  private static void checkRequiredFiles(List<String> packs, Set<String> files, List<String> problems) {
    List<String> required = new ArrayList<>(List.of("org.json", "calendar.json", "tickets.json"));
    packs.forEach(p -> List.of("settings.json", "dashboards.json", "tms.json")
        .forEach(f -> required.add(packFile(p, f))));
    required.stream().filter(f -> !files.contains(f))
        .forEach(f -> problems.add(f + ": not listed in the manifest"));
  }

  private static String packFile(String pack, String file) {
    return "packs/" + pack + "/" + file;
  }

  private static String describe(RuntimeException e) {
    return e.getMessage() != null ? e.getMessage() : e.toString();
  }

  private static Map<String, Long> checkFiles(DemoWorldReader reader, DemoManifest manifest, List<String> problems) {
    Map<String, Long> sizes = new HashMap<>();
    manifest.files().forEach((path, sha) -> {
      Resource resource = reader.resource(path);
      if (!resource.exists()) {
        problems.add(path + ": listed in the manifest but missing");
        return;
      }
      try (InputStream input = resource.getInputStream()) {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long size = 0;
        byte[] buffer = new byte[BUFFER];
        try (DigestInputStream in = new DigestInputStream(input, digest)) {
          for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            size += n;
          }
        }
        sizes.put(path, size);
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equals(sha)) {
          problems.add(path + ": sha256 " + actual + ", manifest says " + sha);
        }
      } catch (IOException | NoSuchAlgorithmException e) {
        problems.add(path + ": unreadable: " + e.getMessage());
      }
    });
    long total = sizes.values().stream().mapToLong(Long::longValue).sum();
    if (total != manifest.bytes()) {
      problems.add("files total " + total + " bytes, manifest says " + manifest.bytes());
    }
    return sizes;
  }

  private static Map<String, Long> checkPack(DemoWorldReader reader, DemoPack pack, Set<String> files,
      Set<String> tickets, String casePrefix, String marker, List<String> problems) {
    Map<String, Long> counts = new LinkedHashMap<>();
    List.of("launches", "items", "tests", "nested steps", "logs", "attachments").forEach(k -> counts.put(k, 0L));
    DemoTms tms = pack.tms();
    Set<String> caseKeys = new HashSet<>();
    tms.cases().forEach(c -> caseKeys.add(c.ref().substring(c.ref().indexOf(':') + 1)));
    Set<String> subtypes = pack.settings().defectTypes().stream().map(DemoPackSettings.DefectType::longName)
        .collect(Collectors.toSet());
    LaunchContext context = new LaunchContext(pack.name(), files, tickets, subtypes, caseKeys, problems);
    Set<String> identities = new HashSet<>();
    List<String> launchNames = new ArrayList<>();
    for (String path : pack.launchFiles()) {
      try {
        DemoLaunchFile launch = reader.launch(path);
        launchNames.add(launch.name());
        String build = launch.build();
        if (build == null) {
          problems.add(path + ": needs exactly one build attribute");
        } else if (!identities.add(launch.name() + "|" + build)) {
          problems.add(path + ": launch '" + launch.name() + "' build " + build + " appears twice in the pack");
        }
        checkLaunch(path, launch, context, counts);
      } catch (RuntimeException e) {
        problems.add(path + ": " + describe(e));
      }
    }
    counts.put("launches", (long) pack.launchFiles().size());
    checkTms(pack.name(), tms, files, tickets, casePrefix, problems, counts);
    checkDashboards(pack.name(), pack.dashboards(), pack.settings(), marker, problems, counts);
    checkSettings(pack.name(), pack.settings(), problems);
    checkPrefixedNames(pack, launchNames, problems);
    counts.put("patterns", (long) pack.settings().patterns().size());
    counts.put("defect subtypes", (long) subtypes.size());
    return counts;
  }

  private record LaunchContext(String pack, Set<String> files, Set<String> tickets, Set<String> subtypes,
                               Set<String> caseKeys, List<String> problems) {

  }

  private static void checkLaunch(String path, DemoLaunchFile launch, LaunchContext ctx, Map<String, Long> counts) {
    placeholders(path, launch.description(), ctx);
    launch.attributes().forEach(a -> placeholders(path, a.value(), ctx));
    text(ctx.problems(), path, "launch name", launch.name(), ValidationConstraints.MAX_NAME_LENGTH, true);
    text(ctx.problems(), path, "launch description", launch.description(),
        ValidationConstraints.MAX_LAUNCH_DESCRIPTION_LENGTH, false);
    attributes(ctx.problems(), path, launch.attributes());
    if (launch.endOffsetMs() < launch.startOffsetMs()) {
      ctx.problems().add(path + ": launch ends before it starts");
    }
    if (!LAUNCH_MODES.contains(launch.mode())) {
      ctx.problems().add(path + ": unknown launch mode " + launch.mode());
    }
    Map<String, DemoItem> seen = new HashMap<>();
    for (DemoItem item : launch.items()) {
      checkItem(path + " " + item.ref(), launch, item, seen, ctx, counts);
      seen.put(item.ref(), item);
    }
  }

  private static void checkItem(String where, DemoLaunchFile launch, DemoItem item, Map<String, DemoItem> seen,
      LaunchContext ctx, Map<String, Long> counts) {
    if (seen.containsKey(item.ref())) {
      ctx.problems().add(where + ": duplicate ref");
    }
    checkTree(where, launch, item, seen, ctx.problems());
    checkRetry(where, item, seen, ctx.problems());
    checkStatus(where, item, ctx.problems());
    checkTexts(where, item, ctx.problems());
    checkIssue(where, item.issue(), ctx);
    placeholders(where, item.name(), ctx);
    placeholders(where, item.description(), ctx);
    item.attributes().forEach(a -> placeholders(where, a.value(), ctx));
    checkLogs(where, launch, item, ctx, counts);
    countItem(item, counts);
  }

  /**
   * The parent is an earlier item, no item starts before its parent (a root item before its launch), nothing ends
   * before it starts, and no item ends after its launch: the generator puts the latest launch end at the generation
   * moment, so a later item end would be in the future.
   */
  private static void checkTree(String where, DemoLaunchFile launch, DemoItem item, Map<String, DemoItem> seen,
      List<String> problems) {
    long parentStart = launch.startOffsetMs();
    if (item.parent() != null) {
      DemoItem parent = seen.get(item.parent());
      if (parent == null) {
        problems.add(where + ": parent " + item.parent() + " is not an earlier item");
      } else {
        parentStart = parent.startOffsetMs();
      }
    }
    if (item.startOffsetMs() < parentStart) {
      problems.add(where + ": starts " + (parentStart - item.startOffsetMs()) + " ms before its parent");
    }
    if (item.endOffsetMs() < item.startOffsetMs()) {
      problems.add(where + ": ends before it starts");
    }
    if (item.endOffsetMs() > launch.endOffsetMs()) {
      problems.add(where + ": ends " + (item.endOffsetMs() - launch.endOffsetMs()) + " ms after its launch");
    }
  }

  private static void checkRetry(String where, DemoItem item, Map<String, DemoItem> seen, List<String> problems) {
    if (item.retryOf() == null) {
      return;
    }
    DemoItem original = seen.get(item.retryOf());
    if (original == null) {
      problems.add(where + ": retryOf " + item.retryOf() + " is not an earlier item");
    } else if (!Objects.equals(original.parent(), item.parent())) {
      problems.add(where + ": retryOf " + item.retryOf() + " has another parent");
    }
    if (!item.retry()) {
      problems.add(where + ": retryOf without retry");
    }
  }

  /**
   * The status is known, and the item does not ask for an analysis on finish.
   */
  private static void checkStatus(String where, DemoItem item, List<String> problems) {
    if (item.status() != null && StatusEnum.fromValue(item.status()).isEmpty()) {
      problems.add(where + ": unknown status " + item.status());
    }
    item.attributes().stream().map(DemoAttribute::key).filter(IMMEDIATE_ANALYSIS::contains)
        .forEach(k -> problems.add(where + ATTRIBUTE + k + " would start an analysis on finish"));
  }

  /**
   * Item texts the server would trim or cut.
   */
  private static void checkTexts(String where, DemoItem item, List<String> problems) {
    text(problems, where, "name", item.name(), ValidationConstraints.MAX_TEST_ITEM_NAME_LENGTH, true);
    text(problems, where, "description", item.description(), MAX_ITEM_DESCRIPTION_LENGTH, false);
    if (item.testCaseId() != null && item.testCaseId().length() > MAX_TEST_CASE_ID_LENGTH) {
      problems.add(where + ": testCaseId longer than " + MAX_TEST_CASE_ID_LENGTH);
    }
    attributes(problems, where, item.attributes());
    if (item.issue() != null) {
      text(problems, where, "issue comment", item.issue().comment(), ValidationConstraints.MAX_DESCRIPTION_LENGTH,
          false);
    }
  }

  /**
   * Placeholders and attachments of the logs, and no log after the end of its launch (it would be in the future).
   */
  private static void checkLogs(String where, DemoLaunchFile launch, DemoItem item, LaunchContext ctx,
      Map<String, Long> counts) {
    for (DemoLogEntry log : item.logs()) {
      placeholders(where, log.message(), ctx);
      if (log.offsetMs() > launch.endOffsetMs()) {
        ctx.problems().add(where + ": log at " + (log.offsetMs() - launch.endOffsetMs()) + " ms after its launch");
      }
      if (log.attachment() != null) {
        increment(counts, "attachments");
        if (!ctx.files().contains(log.attachment())) {
          ctx.problems().add(where + ": attachment " + log.attachment() + " is not in the manifest");
        }
      }
    }
  }

  private static void countItem(DemoItem item, Map<String, Long> counts) {
    increment(counts, "items");
    add(counts, "logs", item.logs().size());
    if ("STEP".equals(item.type()) && item.hasStats()) {
      increment(counts, "tests");
    }
    if (!item.hasStats()) {
      increment(counts, "nested steps");
    }
  }

  private static void placeholders(String where, String text, LaunchContext ctx) {
    DemoCasePlaceholders.keys(text).stream().filter(k -> !ctx.caseKeys().contains(k))
        .forEach(k -> ctx.problems().add(where + ": placeholder ${case:" + k + "} has no TMS case"));
  }

  private static void checkIssue(String where, DemoIssue issue, LaunchContext ctx) {
    if (issue == null) {
      return;
    }
    String subtype = issue.subtypeName();
    if (subtype != null ? !ctx.subtypes().contains(subtype) : !BUILT_IN_ISSUE_TYPES.contains(issue.type())) {
      ctx.problems().add(where + ": unknown defect type " + issue.type());
    }
    if (issue.tickets() != null) {
      issue.tickets().stream().filter(t -> !ctx.tickets().contains(t))
          .forEach(t -> ctx.problems().add(where + ": unknown ticket " + t));
    }
    placeholders(where, issue.comment(), ctx);
  }

  /**
   * The generator calls the settings handlers in-process, past the request validation, so the request limits are
   * checked here.
   */
  private static void checkSettings(String pack, DemoPackSettings settings, List<String> problems) {
    String where = packFile(pack, "settings.json");
    checkSubtypes(where, settings, problems);
    checkPatterns(where, settings, problems);
  }

  private static void checkSubtypes(String where, DemoPackSettings settings, List<String> problems) {
    Set<String> names = new HashSet<>();
    for (DemoPackSettings.DefectType type : settings.defectTypes()) {
      String what = where + " sub-type " + type.longName();
      if (!names.add(type.longName())) {
        problems.add(what + ": long name used twice");
      }
      if (type.group() == null || TestItemIssueGroup.fromValue(type.group()).filter(
          g -> g != TestItemIssueGroup.NOT_ISSUE_FLAG).isEmpty()) {
        problems.add(what + ": unknown group " + type.group());
      }
      length(problems, what, "long name", type.longName(), MIN_SUBTYPE_LONG_NAME,
          MAX_SUBTYPE_LONG_NAME);
      length(problems, what, "short name", type.shortName(), MIN_SUBTYPE_SHORT_NAME,
          MAX_SUBTYPE_SHORT_NAME);
      if (type.color() == null || !type.color().matches(HEX_COLOR_REGEXP)) {
        problems.add(what + ": color " + type.color() + " is not a hex color");
      }
    }
  }

  private static void checkPatterns(String where, DemoPackSettings settings, List<String> problems) {
    Set<String> patterns = new HashSet<>();
    for (DemoPackSettings.Pattern pattern : settings.patterns()) {
      String what = where + " pattern " + pattern.name();
      if (pattern.name() == null || !patterns.add(pattern.name().toLowerCase(Locale.ROOT))) {
        problems.add(what + ": name missing or used twice");
      }
      if (!Set.of("STRING", "REGEX").contains(pattern.type())) {
        problems.add(what + ": unknown type " + pattern.type());
      }
      if (pattern.value() == null || pattern.value().isBlank()) {
        problems.add(what + ": no value");
      }
    }
  }

  /**
   * The names a pack gets outside the projects of the demo world ({@link DemoNames}) still fit their columns: every
   * name with the prefix, and filters, dashboards and top-level folders also with the longest suffix.
   */
  private static void checkPrefixedNames(DemoPack pack, List<String> launchNames, List<String> problems) {
    String where = "pack " + pack.name() + " with the prefix '" + DemoNames.PREFIX + "'";
    int prefix = DemoNames.PREFIX.length();
    int suffixed = prefix + DemoNames.LONGEST_SUFFIX.length();
    launchNames.forEach(n -> prefixed(problems, where, "launch", n, prefix, ValidationConstraints.MAX_NAME_LENGTH));
    pack.dashboards().filters().forEach(f -> prefixed(problems, where, "filter", f.name(), suffixed,
        MAX_FILTER_NAME_LENGTH));
    pack.dashboards().dashboards().forEach(d -> prefixed(problems, where, "dashboard", d.name(), suffixed,
        MAX_DASHBOARD_NAME_LENGTH));
    pack.settings().patterns().forEach(p -> prefixed(problems, where, "pattern", p.name(), prefix,
        MAX_PATTERN_NAME_LENGTH));
    DemoTms tms = pack.tms();
    tms.folders().forEach(f -> prefixed(problems, where, "TMS folder", f.name(), suffixed, MAX_TMS_NAME_LENGTH));
    tms.cases().forEach(c -> prefixed(problems, where, "TMS case", c.name(), prefix, MAX_TMS_NAME_LENGTH));
    tms.milestones().forEach(m -> prefixed(problems, where, "TMS milestone", m.name(), prefix, MAX_TMS_NAME_LENGTH));
    tms.plans().forEach(l -> prefixed(problems, where, "TMS plan", l.name(), prefix, MAX_TMS_NAME_LENGTH));
    tms.runs().forEach(r -> prefixed(problems, where, "TMS run", r.name(), prefix,
        ValidationConstraints.MAX_NAME_LENGTH));
  }

  private static void prefixed(List<String> problems, String where, String what, String name, int added, int max) {
    if (name != null && name.length() + added > max) {
      problems.add(where + ": " + what + " '" + name + "' would have " + (name.length() + added)
          + " characters, the limit is " + max);
    }
  }

  private static void named(List<String> problems, String where, String name, int max) {
    length(problems, where, "name", name, MIN_ENTITY_NAME_LENGTH, max);
    if (name != null && !name.equals(name.trim())) {
      problems.add(where + ": name has leading or trailing whitespace");
    }
  }

  private static void entityDescription(List<String> problems, String where, String description) {
    if (description.length() > MAX_ENTITY_DESCRIPTION) {
      problems.add(where + ": description has " + description.length() + " characters with the marker, the limit is "
          + MAX_ENTITY_DESCRIPTION);
    }
  }

  private static void length(List<String> problems, String where, String field, String value, int min, int max) {
    int length = value == null ? 0 : value.length();
    if (length < min || length > max) {
      problems.add(where + ": " + field + " must have " + min + ".." + max + " characters, has " + length);
    }
  }

  private static void checkTms(String pack, DemoTms tms, Set<String> files, Set<String> tickets, String casePrefix,
      List<String> problems, Map<String, Long> counts) {
    String where = packFile(pack, "tms.json");
    Set<String> cases = tms.cases().stream().map(DemoTms.Case::ref).collect(Collectors.toSet());
    checkCases(where, tms, casePrefix, problems);
    Set<String> milestones = tms.milestones().stream().map(DemoTms.Milestone::ref).collect(Collectors.toSet());
    for (DemoTms.Plan p : tms.plans()) {
      ref(problems, where, p.ref(), "milestone", p.milestone(), milestones);
      p.cases().forEach(c -> ref(problems, where, p.ref(), "case", c, cases));
    }
    checkMilestones(where, tms, problems);
    Map<String, Set<String>> planCases = tms.plans().stream()
        .collect(Collectors.toMap(DemoTms.Plan::ref, p -> Set.copyOf(p.cases()), (a, b) -> a));
    tms.runs().forEach(r -> checkRunCases(where, r, planCases, problems));
    Set<String> plans = tms.plans().stream().map(DemoTms.Plan::ref).collect(Collectors.toSet());
    for (DemoTms.Run r : tms.runs()) {
      checkRun(where, r, plans, cases, files, tickets, problems);
    }
    counts.put("folders", (long) tms.folders().size());
    counts.put("cases", (long) tms.cases().size());
    counts.put("steps", tms.cases().stream().mapToLong(c -> c.steps().size()).sum());
    counts.put("milestones", (long) tms.milestones().size());
    counts.put("plans", (long) tms.plans().size());
    counts.put("runs", (long) tms.runs().size());
    // the kit counts an execution per case of a run, results exist only for cases that were run
    counts.put("executions", tms.runs().stream().mapToLong(r -> r.cases().size()).sum());
  }

  /**
   * Each case is in a known folder, and its external id is the case marker prefix followed by the key of its ref
   * ({@code case:RP-1001} -> {@code demo:RP-1001}).
   */
  private static void checkCases(String where, DemoTms tms, String casePrefix, List<String> problems) {
    Set<String> folders = tms.folders().stream().map(DemoTms.Folder::ref).collect(Collectors.toSet());
    for (DemoTms.Case c : tms.cases()) {
      ref(problems, where, c.ref(), "folder", c.folder(), folders);
      boolean matches = c.ref().startsWith(CASE_REF_PREFIX)
          && (casePrefix + c.ref().substring(CASE_REF_PREFIX.length())).equals(c.externalId());
      if (!matches) {
        problems.add(where + " " + c.ref() + ": external id " + c.externalId() + " is not " + casePrefix
            + " followed by the key of the ref");
      }
    }
  }

  private static void checkMilestones(String where, DemoTms tms, List<String> problems) {
    for (DemoTms.Milestone m : tms.milestones()) {
      if (Arrays.stream(TmsMilestoneType.values()).noneMatch(t -> t.name().equals(m.type()))
          || Arrays.stream(TmsMilestoneStatus.values()).noneMatch(t -> t.name().equals(m.status()))) {
        problems.add(where + " " + m.ref() + ": unknown type " + m.type() + " or status " + m.status());
      }
      if (m.endDayOffset() < m.startDayOffset()) {
        problems.add(where + " " + m.ref() + ": ends before it starts");
      }
    }
  }

  /**
   * A run is a manual or synchronized launch of its plan: its cases are cases of the plan, its results are terminal,
   * comments fit the execution comment column, and a ticket is linked only to a failed result (the ticket goes on the
   * defect of the result's item).
   */
  private static void checkRunCases(String where, DemoTms.Run r, Map<String, Set<String>> planCases,
      List<String> problems) {
    String what = where + " " + r.ref();
    if (!RUN_KINDS.contains(r.kind())) {
      problems.add(what + ": unknown kind " + r.kind());
    }
    Set<String> inPlan = planCases.getOrDefault(r.plan(), Set.of());
    r.cases().stream().filter(c -> !inPlan.contains(c))
        .forEach(c -> problems.add(what + ": case " + c + " is not in the plan"));
    for (DemoTms.Result result : r.results()) {
      if (!RESULT_STATUSES.contains(result.status())) {
        problems.add(what + " " + result.testCase() + ": unknown result status " + result.status());
      }
      if (result.comment() != null && result.comment().length() > MAX_EXECUTION_COMMENT_LENGTH) {
        problems.add(what + " " + result.testCase() + ": comment longer than " + MAX_EXECUTION_COMMENT_LENGTH);
      }
      if (result.ticket() != null && !"FAILED".equals(result.status())) {
        problems.add(what + " " + result.testCase() + ": ticket on a " + result.status() + " result");
      }
    }
  }

  private static void checkRun(String where, DemoTms.Run r, Set<String> plans, Set<String> cases, Set<String> files,
      Set<String> tickets, List<String> problems) {
    ref(problems, where, r.ref(), "plan", r.plan(), plans);
    if (!r.hasOneStartForm()) {
      problems.add(where + " " + r.ref() + ": needs either startOffsetMs or startDayOffset with startHoursUtc");
    }
    r.cases().forEach(c -> ref(problems, where, r.ref(), "case", c, cases));
    Set<String> inRun = Set.copyOf(r.cases());
    for (DemoTms.Result result : r.results()) {
      ref(problems, where, r.ref(), "result case", result.testCase(), inRun);
      if (result.ticket() != null && !tickets.contains(result.ticket())) {
        problems.add(where + " " + r.ref() + ": unknown ticket " + result.ticket());
      }
      if (result.screenshot() != null && !files.contains(result.screenshot())) {
        problems.add(where + " " + r.ref() + ": screenshot " + result.screenshot() + " is not in the manifest");
      }
    }
  }

  private static void checkDashboards(String pack, DemoDashboards dashboards, DemoPackSettings settings,
      String marker, List<String> problems, Map<String, Long> counts) {
    String where = packFile(pack, "dashboards.json");
    Set<String> filters = checkFilters(where, dashboards, marker, problems);
    Map<String, Map<String, String>> subtypes = new HashMap<>();
    settings.defectTypes().forEach(t -> subtypes.computeIfAbsent(t.group().toLowerCase(Locale.ROOT),
        g -> new HashMap<>()).put(t.longName(), "subtype:" + t.longName()));
    Set<String> dashboardNames = new HashSet<>();
    for (DemoDashboards.Dashboard dashboard : dashboards.dashboards()) {
      String what = where + " dashboard " + dashboard.name();
      if (!dashboardNames.add(dashboard.name())) {
        problems.add(what + ": name used twice");
      }
      named(problems, what, dashboard.name(), MAX_DASHBOARD_NAME_LENGTH);
      entityDescription(problems, what, DemoWorldDashboardWriter.withMarker(dashboard.description(), marker));
      Set<String> widgetNames = new HashSet<>();
      for (DemoDashboards.Widget widget : dashboard.widgets()) {
        String owner = dashboard.name() + "/" + widget.name();
        if (!widgetNames.add(widget.name())) {
          problems.add(where + " widget " + owner + ": name used twice on the dashboard");
        }
        checkWidget(where, owner, widget, filters, subtypes, problems);
      }
    }
    counts.put("filters", (long) dashboards.filters().size());
    counts.put("dashboards", (long) dashboards.dashboards().size());
    counts.put("widgets", dashboards.dashboards().stream().mapToLong(d -> d.widgets().size()).sum());
  }

  private static Set<String> checkFilters(String where, DemoDashboards dashboards, String marker,
      List<String> problems) {
    Set<String> filters = new HashSet<>();
    for (DemoDashboards.Filter filter : dashboards.filters()) {
      String what = where + " filter " + filter.name();
      if (!filters.add(filter.name())) {
        problems.add(what + ": name used twice");
      }
      named(problems, what, filter.name(), MAX_FILTER_NAME_LENGTH);
      entityDescription(problems, what, DemoWorldDashboardWriter.withMarker(filter.description(), marker));
      int conditions = filter.conditions() == null ? 0 : filter.conditions().size();
      if (conditions < 1 || conditions > MAX_FILTER_CONDITIONS) {
        problems.add(what + ": needs 1.." + MAX_FILTER_CONDITIONS + " conditions, has " + conditions);
      }
      if (filter.orders() == null || filter.orders().isEmpty()) {
        problems.add(what + ": needs at least one order");
      }
    }
    return filters;
  }

  private static void checkWidget(String where, String owner, DemoDashboards.Widget widget, Set<String> filters,
      Map<String, Map<String, String>> subtypes, List<String> problems) {
    String widgetWhere = where + " widget " + owner;
    named(problems, widgetWhere, widget.name(), MAX_WIDGET_NAME_LENGTH);
    if (widget.description() != null) {
      entityDescription(problems, widgetWhere, widget.description());
    }
    if (WidgetType.findByName(widget.type()).isEmpty()) {
      problems.add(widgetWhere + ": unknown widget type " + widget.type());
    }
    try {
      DemoWidgetFields.resolve(widget.fields(), subtypes);
    } catch (IllegalArgumentException e) {
      problems.add(widgetWhere + ": " + e.getMessage());
    }
    if (widget.layout() == null) {
      problems.add(widgetWhere + ": no layout");
    }
    widget.filters().forEach(f -> ref(problems, where, owner, "filter", f, filters));
  }

  /**
   * The server trims names, descriptions and issue comments and cuts some of them at a length limit, without an error.
   * The export must never rely on that: a value that would change is a problem.
   */
  private static void text(List<String> problems, String where, String field, String value, int max,
      boolean required) {
    if (value == null) {
      if (required) {
        problems.add(where + ": " + field + " is missing");
      }
      return;
    }
    if (required && value.isBlank()) {
      problems.add(where + ": " + field + " is blank");
    }
    if (!value.equals(value.trim())) {
      problems.add(where + ": " + field + " has leading or trailing whitespace, which the server trims");
    }
    if (value.length() > max) {
      problems.add(where + ": " + field + " has " + value.length() + " characters, the server keeps " + max);
    }
  }

  /**
   * Attribute keys and values longer than {@link AttributeConverter#MAX_ATTRIBUTE_LENGTH} are cut by the converter;
   * a missing value is refused by the database.
   */
  private static void attributes(List<String> problems, String where, List<DemoAttribute> attributes) {
    if (attributes == null) {
      return;
    }
    for (DemoAttribute a : attributes) {
      if (a.value() == null || a.value().isBlank()) {
        problems.add(where + ATTRIBUTE + a.key() + " has no value");
      } else if (a.value().length() > AttributeConverter.MAX_ATTRIBUTE_LENGTH) {
        problems.add(where + ATTRIBUTE + a.key() + " value is longer than "
            + AttributeConverter.MAX_ATTRIBUTE_LENGTH);
      }
      if (a.key() != null && a.key().length() > AttributeConverter.MAX_ATTRIBUTE_LENGTH) {
        problems.add(where + ": attribute key longer than " + AttributeConverter.MAX_ATTRIBUTE_LENGTH);
      }
    }
  }

  private static void ref(List<String> problems, String where, String owner, String kind, String ref,
      Set<String> known) {
    if (!known.contains(ref)) {
      problems.add(where + " " + owner + ": unknown " + kind + " " + ref);
    }
  }

  private static void checkProject(DemoOrg.Project project, List<String> problems) {
    if (project.name() == null || !PROJECT_NAME.matcher(project.name()).matches()) {
      problems.add("org.json project " + project.slug() + ": name '" + project.name() + "' is not a valid project "
          + "name (3-60 letters, digits, spaces, . ' _ -)");
    }
    if (project.slug() == null || !PROJECT_SLUG.matcher(project.slug()).matches()) {
      problems.add("org.json project " + project.slug() + ": not a valid project slug (3-60 lower-case letters, "
          + "digits and single hyphens)");
    }
  }

  private static void compare(List<String> problems, String what, Number claimed, long actual) {
    if (claimed == null || claimed.longValue() != actual) {
      problems.add("count '" + what + "': manifest says " + claimed + ", files have " + actual);
    }
  }

  private static void increment(Map<String, Long> counts, String key) {
    add(counts, key, 1);
  }

  private static void add(Map<String, Long> counts, String key, long n) {
    counts.merge(key, n, Long::sum);
  }
}
