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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoManifest;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads and validates the world shipped in {@code classpath:demo/world/}, and checks that each validation rule
 * catches a broken copy of it (read through a {@code file:} location, like the override property).
 */
class DemoWorldReaderTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String FIRST_LAUNCH = "packs/start/launches/001-api-tests-N11-b243.json";
  private static final String SETTINGS = "packs/start/settings.json";
  private static final String TMS = "packs/start/tms.json";
  private static final String DASHBOARDS = "packs/start/dashboards.json";

  @TempDir
  Path dir;

  private static DemoWorldReader shipped() {
    return new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
  }

  private DemoWorldReader copy() {
    return new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), "file:" + dir.toAbsolutePath());
  }

  // ------------------------------------------------------------------ the shipped world

  @Test
  void shippedWorldIsValid() {
    assertThat(DemoWorldValidator.validate(shipped())).isEmpty();
  }

  @Test
  void shippedWorldHasTheThreePacksInFormat2() {
    DemoWorldReader reader = shipped();
    DemoManifest manifest = reader.manifest();
    assertThat(manifest.format()).isEqualTo("rp-demo-export/2");
    assertThat(reader.packs()).containsExactly("hero", "start", "team");
    assertThat(reader.org().projects()).extracting("slug")
        .containsExactly("demo-quality-hub", "demo-getting-started", "demo-auto-analyzer");
    assertThat(reader.org().projects()).extracting("name")
        .containsExactly("Demo Quality Hub", "Demo Getting Started", "Demo Auto-Analyzer");
    assertThat(reader.org().projects()).extracting("pack").containsExactly("hero", "start", "team");
    assertThat(reader.org().markers().launchUuidPrefix()).isEqualTo(DemoUuids.PREFIX + "-");
    for (String name : reader.packs()) {
      DemoPack pack = reader.pack(name);
      Map<String, Long> counts = manifest.counts().packs().get(name);
      assertThat(pack.launchFiles()).hasSize(counts.get("launches").intValue()).isSorted();
      assertThat(reader.launches(pack).mapToLong(l -> l.items().size()).sum()).isEqualTo(counts.get("items"));
      assertThat(pack.tms().cases()).hasSize(counts.get("cases").intValue());
      assertThat(pack.dashboards().dashboards()).hasSize(counts.get("dashboards").intValue());
    }
    assertThat(reader.calendar().nightStart().anchorBackSeconds()).isEqualTo(2700);
  }

  @Test
  void runsKeepTheirDescriptions() throws IOException {
    DemoTms tms = shipped().pack("start").tms();
    JsonNode exported;
    try (InputStream in = shipped().resource("packs/start/tms.json").getInputStream()) {
      exported = JSON.readTree(in);
    }
    assertThat(tms.runs()).isNotEmpty().hasSize(exported.get("runs").size());
    for (int i = 0; i < tms.runs().size(); i++) {
      assertThat(tms.runs().get(i).description()).as(tms.runs().get(i).ref())
          .isNotBlank().isEqualTo(exported.get("runs").get(i).get("description").asString());
    }
  }

  @Test
  void ticketsCarryTheirTracker() {
    assertThat(shipped().tickets()).isNotEmpty().allSatisfy(t -> {
      assertThat(t.btsUrl()).startsWith("https://");
      assertThat(t.key()).startsWith(t.btsProject() + "-");
    });
  }

  @Test
  void launchFileIsTyped() {
    DemoLaunchFile launch = shipped().launch(FIRST_LAUNCH);
    assertThat(launch.build()).isEqualTo("5.14.0-b243");
    assertThat(launch.attributes()).allSatisfy(a -> assertThat(a.system()).isNotNull());
    DemoItem test = launch.items().stream().filter(i -> "STEP".equals(i.type()) && i.hasStats()).findFirst()
        .orElseThrow();
    assertThat(test.attributes()).extracting(DemoAttribute::key).contains("tms_id");
    String tmsId = test.attributes().stream().filter(a -> "tms_id".equals(a.key())).findFirst().orElseThrow().value();
    assertThat(DemoCasePlaceholders.keys(tmsId)).hasSize(1);
    assertThat(test.status()).isIn("passed", "failed", "skipped");
  }

  @Test
  void launchesAreReadOneAtATime() {
    AtomicInteger launchReads = new AtomicInteger();
    ResourceLoader counting = new DefaultResourceLoader() {
      @Override
      public Resource getResource(String location) {
        if (location.contains("/launches/")) {
          launchReads.incrementAndGet();
        }
        return super.getResource(location);
      }
    };
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(),
        counting, DemoWorldReader.DEFAULT_LOCATION);
    DemoPack pack = reader.pack("start");
    assertThat(launchReads).hasValue(0);
    assertThat(reader.launches(pack).findFirst()).isPresent();
    assertThat(launchReads).hasValue(1);
  }

  @Test
  void attachmentResolves() throws IOException {
    DemoWorldReader reader = shipped();
    String attachment = reader.manifest().files().keySet().stream().filter(f -> f.startsWith("attachments/"))
        .findFirst().orElseThrow();
    try (InputStream in = reader.resource(attachment).getInputStream()) {
      assertThat(in.readAllBytes()).isNotEmpty();
    }
  }

  @Test
  void unknownPackIsRejected() {
    assertThatThrownBy(() -> shipped().pack("not-bundled")).isInstanceOf(ReportPortalException.class);
  }

  // ------------------------------------------------------------------ broken copies

  @Test
  void validCopyThroughFileLocation() throws IOException {
    copyShipped();
    assertThat(DemoWorldValidator.validate(copy())).isEmpty();
  }

  @Test
  void attributeWithoutSystemFlagParses() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ArrayNode) launch.get("attributes")).forEach(a -> ((ObjectNode) a).remove("system")));
    assertThat(DemoWorldValidator.validate(copy())).isEmpty();
    DemoAttribute attribute = copy().launch(FIRST_LAUNCH).attributes().getFirst();
    assertThat(attribute.system()).isNull();
    assertThat(attribute.isSystem()).isFalse();
  }

  @Test
  void missingFormatIsAReportPortalException() throws IOException {
    copyShipped();
    editManifest(m -> m.putNull("format"));
    assertThatThrownBy(() -> copy().manifest()).isInstanceOf(ReportPortalException.class)
        .hasMessageContaining("Unsupported demo world format 'null'");
  }

  @Test
  void projectNeedsAPack() throws IOException {
    copyShipped();
    editJson("org.json", org -> ((ObjectNode) org.get("projects").get(1)).put("pack", ""));
    assertThat(DemoWorldValidator.validate(copy())).contains("org.json project demo-getting-started: no pack");
  }

  @Test
  void projectNameAndSlugFollowTheProjectRules() throws IOException {
    copyShipped();
    editJson("org.json", org -> ((ObjectNode) org.get("projects").get(1)).put("name", "Demo: Getting Started")
        .put("slug", "Demo_Getting_Started"));
    assertThat(DemoWorldValidator.validate(copy())).contains(
        "org.json project Demo_Getting_Started: name 'Demo: Getting Started' is not a valid project name (3-60 "
            + "letters, digits, spaces, . ' _ -)",
        "org.json project Demo_Getting_Started: not a valid project slug (3-60 lower-case letters, digits and single "
            + "hyphens)");
  }

  /**
   * A world may name a pack this server does not bundle; that project stays empty.
   */
  @Test
  void projectPackThatIsNotBundledIsAllowed() throws IOException {
    copyShipped();
    editJson("org.json", org -> ((ObjectNode) org.get("projects").get(1)).put("pack", "not-bundled"));
    assertThat(DemoWorldValidator.validate(copy())).isEmpty();
  }

  @Test
  void filesTheReaderOpensMustBeInTheManifest() throws IOException {
    copyShipped();
    long size = Files.size(dir.resolve(TMS));
    editManifest(m -> {
      ((ObjectNode) m.get("files")).remove(TMS);
      m.put("bytes", m.get("bytes").asLong() - size);
    });
    assertThat(DemoWorldValidator.validate(copy())).containsExactly(TMS + ": not listed in the manifest");
  }

  @Test
  void caseExternalIdMustBeTheMarkerPrefixAndTheKey() throws IOException {
    copyShipped();
    editJson(TMS, tms -> ((ObjectNode) tms.get("cases").get(0)).put("externalId", "other:RP-1001"));
    assertThat(DemoWorldValidator.validate(copy())).singleElement().asString()
        .endsWith("case:RP-1001: external id other:RP-1001 is not demo: followed by the key of the ref");
  }

  @Test
  void unsupportedFormat() throws IOException {
    copyShipped();
    editManifest(m -> m.put("format", "rp-demo-export/1"));
    assertThatThrownBy(() -> copy().manifest()).isInstanceOf(ReportPortalException.class)
        .hasMessageContaining("rp-demo-export/1");
    assertThat(DemoWorldValidator.validate(copy())).singleElement().asString().contains("Unsupported");
  }

  @Test
  void shaMismatch() throws IOException {
    copyShipped();
    Files.writeString(dir.resolve("tickets.json"), " ", java.nio.file.StandardOpenOption.APPEND);
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.startsWith("tickets.json: sha256"))
        .anyMatch(p -> p.startsWith("files total"));
  }

  @Test
  void missingFile() throws IOException {
    copyShipped();
    String attachment = shipped().manifest().files().keySet().stream().filter(f -> f.startsWith("attachments/"))
        .findFirst().orElseThrow();
    Files.delete(dir.resolve(attachment));
    assertThat(DemoWorldValidator.validate(copy())).contains(attachment + ": listed in the manifest but missing");
  }

  @Test
  void countMismatch() throws IOException {
    copyShipped();
    editManifest(m -> {
      ObjectNode start = (ObjectNode) m.get("counts").get("packs").get("start");
      start.put("items", start.get("items").asLong() + 1);
    });
    assertThat(DemoWorldValidator.validate(copy())).singleElement().asString().startsWith("count 'start items'");
  }

  @Test
  void parentMustBeAnEarlierItem() throws IOException {
    copyShipped();
    editLaunch(launch -> {
      ArrayNode items = (ArrayNode) launch.get("items");
      ((ObjectNode) items.get(1)).put("parent", "i2");
      ((ObjectNode) items.get(3)).put("parent", "i9999");
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith("i1: parent i2 is not an earlier item"))
        .anyMatch(p -> p.endsWith("i3: parent i9999 is not an earlier item"));
  }

  @Test
  void retryOfMustResolve() throws IOException {
    copyShipped();
    editLaunch(launch -> {
      ObjectNode item = (ObjectNode) launch.get("items").get(2);
      item.put("retry", true);
      item.put("retryOf", "i9999");
    });
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("retryOf i9999 is not an earlier item"));
  }

  @Test
  void unknownSubtype() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(1)).set("issue",
        JSON.createObjectNode().put("type", "subtype:No Such Type").put("comment", "")
            .set("tickets", JSON.createArrayNode())));
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith("unknown defect type subtype:No Such Type"));
  }

  @Test
  void unknownTicket() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(1)).set("issue",
        JSON.createObjectNode().put("type", "pb001").put("comment", "")
            .set("tickets", JSON.createArrayNode().add("BUG-0"))));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("unknown ticket BUG-0"));
  }

  @Test
  void danglingAttachment() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(1).get("logs").get(0))
        .put("attachment", "attachments/0000000000000000-none.png"));
    // the count of attachments changes too
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith("attachment attachments/0000000000000000-none.png is not in the manifest"));
  }

  @Test
  void childBeforeParent() throws IOException {
    copyShipped();
    editLaunch(launch -> {
      ObjectNode suite = (ObjectNode) launch.get("items").get(0);
      ObjectNode child = (ObjectNode) launch.get("items").get(1);
      child.put("startOffsetMs", suite.get("startOffsetMs").asLong() - 1);
    });
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("i1: starts 1 ms before its parent"));
  }

  @Test
  void rootBeforeLaunch() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(0))
        .put("startOffsetMs", launch.get("startOffsetMs").asLong() - 5));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("i0: starts 5 ms before its parent"));
  }

  @Test
  void itemEndsAfterItsLaunch() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(1))
        .put("endOffsetMs", launch.get("endOffsetMs").asLong() + 7));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("i1: ends 7 ms after its launch"));
  }

  @Test
  void logAfterItsLaunch() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch.get("items").get(1).get("logs").get(0))
        .put("offsetMs", launch.get("endOffsetMs").asLong() + 9));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("i1: log at 9 ms after its launch"));
  }

  @Test
  void unknownCasePlaceholder() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ObjectNode) launch).put("description", "Gate: ${case:NOPE-1}"));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.endsWith("${case:NOPE-1} has no TMS case"));
  }

  @Test
  void duplicateBuildInPack() throws IOException {
    copyShipped();
    editLaunch(launch -> ((ArrayNode) launch.get("attributes")).forEach(a -> {
      if ("build".equals(a.get("key").asString())) {
        ((ObjectNode) a).put("value", "5.14.0-b244");
      }
    }));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.contains("appears twice in the pack"));
  }

  @Test
  void validSubtypeRetryAndScreenshot() throws IOException {
    copyShipped();
    editJson(SETTINGS, settings -> ((ArrayNode) settings.get("defectTypes")).add(JSON.createObjectNode()
        .put("group", "system_issue").put("longName", "Environment Down").put("shortName", "ENV")
        .put("color", "#1565c0")));
    editManifest(m -> ((ObjectNode) m.get("counts").get("packs").get("start")).put("defect subtypes", 1));
    editLaunch(launch -> {
      ArrayNode items = (ArrayNode) launch.get("items");
      ((ObjectNode) items.get(1)).set("issue", JSON.createObjectNode().put("type", "subtype:Environment Down")
          .put("comment", "").set("tickets", JSON.createArrayNode()));
      for (int k = 2; k < items.size(); k++) {
        if (items.get(k).get("parent").equals(items.get(k - 1).get("parent"))) {
          ((ObjectNode) items.get(k)).put("retry", true).put("retryOf", items.get(k - 1).get("ref").asString());
          break;
        }
      }
    });
    String attachment = shipped().manifest().files().keySet().stream().filter(f -> f.startsWith("attachments/"))
        .findFirst().orElseThrow();
    editJson(TMS, tms -> ((ObjectNode) firstRun(tms).get("results").get(0)).put("screenshot", attachment));
    assertThat(DemoWorldValidator.validate(copy())).isEmpty();
    DemoLaunchFile launch = copy().launch(FIRST_LAUNCH);
    assertThat(launch.items().get(1).issue().subtypeName()).isEqualTo("Environment Down");
    assertThat(launch.items()).anyMatch(i -> i.retry() && i.retryOf() != null);
  }

  @Test
  void runPinnedToADayIsValid() throws IOException {
    copyShipped();
    editJson(TMS, tms -> firstRun(tms).putNull("startOffsetMs").put("startDayOffset", -18).put("startHoursUtc", 10));
    assertThat(DemoWorldValidator.validate(copy())).isEmpty();
    DemoTms.Run run = copy().pack("start").tms().runs().getFirst();
    assertThat(run.startDayOffset()).isEqualTo(-18);
    assertThat(run.startHoursUtc()).isEqualTo(10d);
  }

  @Test
  void runWithBothStartForms() throws IOException {
    copyShipped();
    editJson(TMS, tms -> firstRun(tms).put("startDayOffset", -18).put("startHoursUtc", 10));
    assertThat(DemoWorldValidator.validate(copy()))
        .singleElement().asString().endsWith("needs either startOffsetMs or startDayOffset with startHoursUtc");
  }

  @Test
  void runWithoutStart() throws IOException {
    copyShipped();
    editJson(TMS, tms -> firstRun(tms).putNull("startOffsetMs"));
    assertThat(DemoWorldValidator.validate(copy()))
        .singleElement().asString().endsWith("needs either startOffsetMs or startDayOffset with startHoursUtc");
  }

  @Test
  void missingPackFileIsAProblemNotAnException() throws IOException {
    copyShipped();
    Files.delete(dir.resolve(TMS));
    assertThat(DemoWorldValidator.validate(copy())).contains(TMS + ": listed in the manifest but missing")
        .anyMatch(p -> p.startsWith("pack start: Unable to read demo world file"));
  }

  @Test
  void missingCalendarIsAProblemNotAnException() throws IOException {
    copyShipped();
    Files.delete(dir.resolve("calendar.json"));
    assertThat(DemoWorldValidator.validate(copy())).contains("calendar.json: listed in the manifest but missing")
        .anyMatch(p -> p.startsWith("unreadable world:"));
  }

  @Test
  void malformedLaunchIsAProblemNotAnException() throws IOException {
    copyShipped();
    editLaunch(launch -> launch.remove("items"));
    assertThat(DemoWorldValidator.validate(copy())).anyMatch(p -> p.startsWith(FIRST_LAUNCH + ": "));
  }

  @Test
  void immediateAnalysisAttributeUnknownStatusAndMode() throws IOException {
    copyShipped();
    editLaunch(launch -> {
      launch.put("mode", "NIGHTLY");
      ObjectNode item = (ObjectNode) launch.get("items").get(1);
      item.put("status", "broken");
      ((ArrayNode) item.get("attributes")).add(JSON.createObjectNode().put("key", "immediateAutoAnalysis")
          .put("value", "true").put("system", true));
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith("unknown launch mode NIGHTLY"))
        .anyMatch(p -> p.endsWith("i1: unknown status broken"))
        .anyMatch(p -> p.endsWith("i1: attribute immediateAutoAnalysis would start an analysis on finish"));
  }

  @Test
  void textsTheServerWouldTrimOrCutAreRejected() throws IOException {
    copyShipped();
    editLaunch(launch -> {
      launch.put("name", "API Tests ");
      launch.put("description", "d".repeat(2049));
      ObjectNode item = (ObjectNode) launch.get("items").get(1);
      item.put("name", "n".repeat(1025));
      item.put("description", " leading space");
      item.put("testCaseId", "t".repeat(1025));
      item.set("issue", JSON.createObjectNode().put("type", "pb001").put("comment", "comment ")
          .set("tickets", JSON.createArrayNode()));
      ArrayNode attributes = (ArrayNode) item.get("attributes");
      attributes.add(JSON.createObjectNode().put("key", "long").put("value", "v".repeat(513)).put("system", false));
      attributes.add(JSON.createObjectNode().put("key", "k".repeat(513)).put("value", "v").put("system", false));
      attributes.add(JSON.createObjectNode().put("key", "tag").putNull("value").put("system", false));
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith(": launch name has leading or trailing whitespace, which the server trims"))
        .anyMatch(p -> p.endsWith(": launch description has 2049 characters, the server keeps 2048"))
        .anyMatch(p -> p.endsWith("i1: name has 1025 characters, the server keeps 1024"))
        .anyMatch(p -> p.endsWith("i1: description has leading or trailing whitespace, which the server trims"))
        .anyMatch(p -> p.endsWith("i1: testCaseId longer than 1024"))
        .anyMatch(p -> p.endsWith("i1: issue comment has leading or trailing whitespace, which the server trims"))
        .anyMatch(p -> p.endsWith("i1: attribute long value is longer than 512"))
        .anyMatch(p -> p.endsWith("i1: attribute key longer than 512"))
        .anyMatch(p -> p.endsWith("i1: attribute tag has no value"));
  }

  @Test
  void settingsOutsideTheRequestLimitsAreRejected() throws IOException {
    copyShipped();
    editJson(SETTINGS, settings -> {
      ArrayNode types = (ArrayNode) settings.get("defectTypes");
      types.add(JSON.createObjectNode().put("group", "not_issue").put("longName", "Nope").put("shortName", "NOPE")
          .put("color", "#ffffff"));
      types.add(JSON.createObjectNode().put("group", "system_issue").put("longName", "Env").put("shortName", "ENVIR")
          .put("color", "red"));
      types.add(JSON.createObjectNode().put("group", "system_issue").put("longName", "Env").put("shortName", "ENV")
          .put("color", "#123456"));
      ((ArrayNode) settings.get("patterns")).add(JSON.createObjectNode().put("name", "Glob").put("type", "GLOB")
          .put("value", "x").put("enabled", true));
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.endsWith("sub-type Nope: unknown group not_issue"))
        .anyMatch(p -> p.endsWith("sub-type Env: short name must have 1..4 characters, has 5"))
        .anyMatch(p -> p.endsWith("sub-type Env: color red is not a hex color"))
        .anyMatch(p -> p.endsWith("sub-type Env: long name used twice"))
        .anyMatch(p -> p.endsWith("pattern Glob: unknown type GLOB"));
  }

  @Test
  void dashboardsOutsideTheRequestLimitsAreRejected() throws IOException {
    copyShipped();
    editJson(DASHBOARDS, dashboards -> {
      ObjectNode dashboard = (ObjectNode) dashboards.get("dashboards").get(0);
      dashboard.put("description", "d".repeat(1490));
      ObjectNode widget = (ObjectNode) dashboard.get("widgets").get(0);
      widget.put("type", "pieChart");
      ((ArrayNode) widget.get("fields")).add("defects.system_issue.@Nope");
      ((ObjectNode) dashboard.get("widgets").get(1)).put("name", widget.get("name").asString());
      ObjectNode filter = (ObjectNode) dashboards.get("filters").get(0);
      filter.put("name", "ab");
      filter.set("orders", JSON.createArrayNode());
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.contains("description has 1517 characters with the marker, the limit is 1500"))
        .anyMatch(p -> p.endsWith(": unknown widget type pieChart"))
        .anyMatch(p -> p.endsWith("Defect sub-type 'Nope' not found in system_issue"))
        .anyMatch(p -> p.endsWith(": name used twice on the dashboard"))
        .anyMatch(p -> p.endsWith("filter ab: name must have 3..128 characters, has 2"))
        .anyMatch(p -> p.endsWith("filter ab: needs at least one order"));
  }

  @Test
  void runsOutsideTheTmsRulesAreRejected() throws IOException {
    copyShipped();
    editJson(TMS, tms -> {
      ((ObjectNode) tms.get("milestones").get(0)).put("type", "EPIC");
      ObjectNode run = firstRun(tms);
      run.put("kind", "robot");
      ((ArrayNode) run.get("cases")).add("case:MT-99");
      ObjectNode result = (ObjectNode) run.get("results").get(0);
      result.put("status", "PASSED").put("ticket", "BUG-302").put("comment", "c".repeat(1001));
      ((ObjectNode) run.get("results").get(1)).put("status", "BLOCKED");
    });
    assertThat(DemoWorldValidator.validate(copy()))
        .anyMatch(p -> p.contains("unknown type EPIC or status"))
        .anyMatch(p -> p.endsWith(": unknown kind robot"))
        .anyMatch(p -> p.endsWith(": case case:MT-99 is not in the plan"))
        .anyMatch(p -> p.endsWith(": ticket on a PASSED result"))
        .anyMatch(p -> p.endsWith(": comment longer than 1000"))
        .anyMatch(p -> p.endsWith(": unknown result status BLOCKED"));
  }

  @Test
  void placeholdersAreReplaced() {
    assertThat(DemoCasePlaceholders.replace("Test case `${case:RP-1001}` and ${case:MT-23}.", k -> "TC" + k.length()))
        .isEqualTo("Test case `TC7` and TC5.");
    assertThat(DemoCasePlaceholders.replace("no placeholder", k -> "x")).isEqualTo("no placeholder");
    assertThat(DemoCasePlaceholders.replace(null, k -> "x")).isNull();
    assertThat(DemoCasePlaceholders.replace("${case:A}", k -> "$1\\")).isEqualTo("$1\\");
  }

  // ------------------------------------------------------------------ helpers

  private void copyShipped() throws IOException {
    DemoWorldReader reader = shipped();
    List<String> paths = new java.util.ArrayList<>(reader.manifest().files().keySet());
    paths.add(DemoWorldReader.MANIFEST_FILE);
    for (String path : paths) {
      Path target = dir.resolve(path);
      Files.createDirectories(target.getParent());
      try (InputStream in = reader.resource(path).getInputStream()) {
        Files.write(target, in.readAllBytes());
      }
    }
  }

  private void editManifest(Consumer<ObjectNode> edit) throws IOException {
    Path path = dir.resolve(DemoWorldReader.MANIFEST_FILE);
    ObjectNode manifest = (ObjectNode) JSON.readTree(Files.readString(path));
    edit.accept(manifest);
    Files.writeString(path, JSON.writeValueAsString(manifest));
  }

  /**
   * Edits the first launch file and updates its sha256 and the total size in the manifest, so that only the rule
   * under test can fail.
   */
  private void editLaunch(Consumer<ObjectNode> edit) throws IOException {
    editJson(FIRST_LAUNCH, edit);
  }

  /**
   * Edits a JSON file of the copy and updates its sha256 and the total size in the manifest.
   */
  private void editJson(String file, Consumer<ObjectNode> edit) throws IOException {
    Path path = dir.resolve(file);
    long before = Files.size(path);
    JsonNode json = JSON.readTree(Files.readString(path));
    edit.accept((ObjectNode) json);
    Files.writeString(path, JSON.writeValueAsString(json));
    String sha = sha256(Files.readAllBytes(path));
    long delta = Files.size(path) - before;
    editManifest(m -> {
      ((ObjectNode) m.get("files")).put(file, sha);
      m.put("bytes", m.get("bytes").asLong() + delta);
    });
  }

  private ObjectNode firstRun(ObjectNode tms) {
    return (ObjectNode) tms.get("runs").get(0);
  }

  private static String sha256(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
