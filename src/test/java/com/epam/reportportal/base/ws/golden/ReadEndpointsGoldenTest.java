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

package com.epam.reportportal.base.ws.golden;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_LAUNCH_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_START_TIME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_HAS_STATS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.history.TestItemHistory;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * Compares the answers of the read endpoints with the recorded ones: ids, order and totals for a corpus of filters and
 * sorts, the whole JSON for the main endpoints. The expected files in {@code src/test/resources/golden} were recorded
 * before the queries were optimized, so a difference means changed behaviour. Run with the environment variable
 * {@code GOLDEN_RECORD=true} to record them again after an intended change.
 */
@Sql("/db/golden/golden-read-fill.sql")
class ReadEndpointsGoldenTest extends BaseMvcTest {

  private static final Path GOLDEN_DIR = Path.of("src/test/resources/golden");
  private static final boolean RECORD = Boolean.parseBoolean(System.getenv("GOLDEN_RECORD"));
  private static final String BASE = "/v1/golden";
  private static final long LAUNCH_1 = 9001L;
  private static final long LAUNCH_5 = 9005L;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private JsonMapper jsonMapper;

  @Autowired
  private TestItemRepository testItemRepository;

  @Test
  void launchFilters() throws Exception {
    List<String> filters = List.of(
        "",
        "filter.cnt.name=alpha",
        "filter.!cnt.name=alpha",
        "filter.eq.number=3",
        "filter.eq.status=FAILED",
        "filter.in.status=FAILED,PASSED",
        "filter.!in.status=FAILED",
        "filter.ne.status=PASSED",
        "filter.eq.user=golden2@example.com",
        "filter.ne.user=golden2@example.com",
        "filter.in.user=golden2@example.com,golden3@example.com",
        "filter.!in.user=golden2@example.com",
        "filter.ea.user=golden3@example.com",
        "filter.cnt.user=GOLDEN",
        "filter.!cnt.user=golden3",
        "filter.ex.user=true",
        "filter.ex.user=false",
        "filter.eq.hasRetries=true",
        "filter.btw.startTime=1580522400000,1580565600000",
        "filter.has.compositeAttribute=build:b1",
        "filter.has.compositeAttribute=build:b1,env:dev",
        "filter.!has.compositeAttribute=env:qa",
        "filter.any.compositeAttribute=smoke,build:b2",
        "filter.has.attributeKey=env",
        "filter.any.attributeValue=smoke,qa",
        "filter.ex.attributeKey=true",
        "filter.gte.statistics$executions$failed=2",
        "filter.eq.statistics$executions$failed=0",
        "filter.!gte.statistics$executions$failed=1",
        "filter.lte.statistics$executions$total=0",
        "filter.eq.statistics$defects$unknown$xx001=0",
        "filter.gte.statistics$executions$failed=1&filter.lte.statistics$executions$total=13",
        "filter.gte.statistics$defects$product_bug$pb_golden=1&filter.eq.user=golden2@example.com",
        "filter.gte.statistics$executions$total=11&filter.has.compositeAttribute=env:qa",
        "filter.in.user=golden2@example.com&filter.has.attributeKey=env&filter.in.status=FAILED",
        "filter.eq.mode=DEBUG",
        "filter.eq.unknown=1");
    List<String> sorts = List.of(
        "page.sort=startTime,number,DESC",
        "page.sort=name,ASC",
        "page.sort=user,DESC",
        "page.sort=status,ASC",
        "page.sort=statistics$executions$failed,DESC",
        "page.sort=statistics$executions$total,ASC&page.sort=statistics$defects$to_investigate$total,DESC",
        "page.sort=statistics$defects$unknown$xx001,DESC",
        "page.sort=attributeKey,ASC");

    List<String> urls = new ArrayList<>();
    for (String path : List.of("/launch", "/launch/latest", "/launch/mode")) {
      filters.forEach(filter -> urls.add(url(path, filter, sorts.get(0), "page.size=5")));
      sorts.forEach(sort -> urls.add(url(path, sort, "page.size=4&page.page=2")));
      sorts.forEach(sort -> urls.add(url(path, sort, "page.size=50",
          "filter.gte.statistics$executions$passed=5&filter.ne.status=STOPPED")));
      filters.forEach(filter -> urls.add(url(path, filter, sorts.get(4), "page.size=3&page.page=2")));
    }
    compareIds("launch-filters.txt", urls);
  }

  @Test
  void itemFilters() throws Exception {
    List<String> filters = List.of(
        "",
        "filter.eq.status=FAILED",
        "filter.ne.status=FAILED",
        "filter.in.status=FAILED,SKIPPED",
        "filter.!in.status=PASSED",
        "filter.!in.status=PASSED,FAILED,SKIPPED,IN_PROGRESS,INTERRUPTED",
        "filter.ea.status=PASSED,FAILED",
        "filter.ex.status=true",
        "filter.ex.status=false",
        "filter.!ex.status=true",
        "filter.ex.status=1",
        "filter.eq.type=STEP",
        "filter.ne.type=STEP",
        "filter.in.type=SUITE,TEST",
        "filter.!in.type=STEP,BEFORE_METHOD",
        "filter.in.status=FAILED&filter.in.type=STEP",
        "filter.in.status=FAILED,PASSED&filter.eq.hasChildren=false&filter.eq.hasStats=true",
        "filter.!in.status=PASSED&filter.eq.hasChildren=false",
        "filter.in.status=FAILED&filter.has.compositeAttribute=feature:f1",
        "filter.in.status=FAILED&filter.gte.statistics$defects$product_bug$total=1",
        "filter.cnt.name=login",
        "filter.eq.hasStats=false",
        "filter.eq.hasRetries=true",
        "filter.level.path=2",
        "filter.under.path={L}002",
        "filter.eq.parentId={L}002",
        "filter.ex.parentId=true",
        "filter.eq.uniqueId=auto:golden12",
        "filter.eq.testCaseHash=77012",
        "filter.eq.testCaseId=case13",
        "filter.gte.duration=2",
        "filter.gte.endTime=1580601600000",
        "filter.in.issueType=ti001,pb_golden",
        "filter.!in.issueType=pb_golden",
        "filter.ex.issueType=true",
        "filter.ex.issueType=false",
        "filter.eq.autoAnalyzed=true",
        "filter.eq.ignoreAnalyzer=false&filter.in.status=FAILED",
        "filter.cnt.issueComment=issue",
        "filter.any.ticketId=GOLD-1,GOLD-3",
        "filter.has.ticketId=GOLD-1,GOLD-2",
        "filter.ex.ticketId=true",
        "filter.ex.ticketId=false&filter.in.status=FAILED",
        "filter.any.patternName=golden pattern two",
        "filter.has.patternName=golden pattern one,golden pattern two",
        "filter.any.clusterId=90011,90051",
        "filter.has.clusterId=90011,90012",
        "filter.has.compositeAttribute=feature:f1",
        "filter.!has.compositeAttribute=feature:f1",
        "filter.any.compositeAttribute=nokey1,feature:f2",
        "filter.has.compositeAttribute=build:b1",
        "filter.has.levelAttribute=build:b1,feature:f0",
        "filter.has.compositeSystemAttribute=hidden:system",
        "filter.has.attributeKey=feature",
        "filter.any.attributeValue=emptykey",
        "filter.eq.key=p1",
        "filter.cnt.value=v12",
        "filter.gte.statistics$executions$failed=1",
        "filter.eq.statistics$executions$failed=0",
        "filter.!gte.statistics$executions$passed=1",
        "filter.gte.statistics$executions$total=1&filter.eq.statistics$executions$passed=0",
        "filter.gte.statistics$defects$product_bug$pb_golden=1",
        "filter.eq.statistics$defects$unknown$xx001=0",
        "filter.eq.launchOwner=golden2@example.com",
        "filter.cnt.status=FAIL",
        "filter.eq.status=UNKNOWN",
        "predefinedFilter.collapsed=true",
        "predefinedFilter.collapsed=true&filter.in.status=PASSED,FAILED",
        "predefinedFilter.collapsed=true&filter.!in.type=STEP");
    List<String> sorts = List.of(
        "page.sort=startTime,ASC",
        "page.sort=status,ASC",
        "page.sort=status,DESC",
        "page.sort=type,ASC",
        "page.sort=name,DESC",
        "page.sort=endTime,ASC",
        "page.sort=clusterId,ASC",
        "page.sort=clusterId,DESC",
        "page.sort=issueType,ASC",
        "page.sort=ticketId,ASC",
        "page.sort=patternName,DESC",
        "page.sort=launchOwner,ASC",
        "page.sort=attributeKey,ASC",
        "page.sort=statistics$executions$failed,DESC",
        "page.sort=statistics$defects$product_bug$total,DESC&page.sort=statistics$executions$passed,ASC",
        "page.sort=statistics$defects$unknown$xx001,ASC");

    List<String> urls = new ArrayList<>();
    for (long launch : List.of(LAUNCH_1, LAUNCH_5)) {
      String path = "/item/v2";
      String scope = "providerType=launch&launchId=" + launch;
      String prefix = String.valueOf(1000 + launch - 9000);
      filters.forEach(filter -> urls.add(
          url(path, scope, filter.replace("{L}", prefix), sorts.get(0), "page.size=6")));
      sorts.forEach(sort -> urls.add(url(path, scope, sort, "page.size=5&page.page=2")));
      sorts.forEach(sort -> urls.add(url(path, scope, sort, "page.size=4", "filter.in.status=FAILED,PASSED")));
      filters.forEach(filter -> urls.add(url("/item/statistics", scope, filter.replace("{L}", prefix))));
    }
    for (String filter : filters) {
      String resolved = filter.replace("{L}", "1001");
      urls.add(url("/item", "filter.eq.launchId=9001", resolved, sorts.get(3), "page.size=4&page.page=2"));
      urls.add(url("/item", "filterId=9001&isLatest=false&launchesLimit=5", resolved, sorts.get(0), "page.size=7"));
      urls.add(url("/item", "filterId=9002&isLatest=true&launchesLimit=20", resolved, sorts.get(1), "page.size=7"));
      urls.add(url("/item/v2", "providerType=baseline&launchId=9001&baselineLaunchId=9002", resolved, sorts.get(0),
          "page.size=7"));
    }
    compareIds("item-filters.txt", urls);
  }

  /**
   * Without the sorts by composite criteria: they compare arrays whose order depends on the query plan.
   */
  @Test
  @Sql({"/db/golden/golden-read-fill.sql", "/db/golden/golden-attributes-fill.sql"})
  void attributeFilters() throws Exception {
    List<String> values = List.of("env:qa", "env:", "env", "qa", "Env:QA", "smoke", ":smoke", "missing", "agent:golden",
        "hidden", "nul:sys", "sys", "", ":", "x", ":x", "x:y", ":x:y", "a:", "a:bb", "a:bb:c", "bb:c", "a:bb:", "null",
        "http://h:80/p?q=1", "url:http://h:80/p?q=1", "it's {a}\\,b\\c", "quote\"q:it's {a}\\,b\\c", " env:qa ",
        "env:qa,smoke", "env:qa,env:dev", "env:qa,build:", "env:qa,missing", "env,build", "qa,b2", ",env:qa");
    List<String> operators = List.of("has", "!has", "any", "!any");
    List<String> others = List.of("ex.{c}=true", "ex.{c}=false", "!ex.{c}=true", "!ex.{c}=false", "ex.{c}=1", "cnt.{c}=en",
        "!cnt.{c}=en", "eq.{c}=env", "ne.{c}=env", "in.{c}=env,qa", "ea.{c}=env", "has.{c}=env&filter.has.name=a",
        "has.{c}=env&filter.cnt.{c}=qa", "has.{c}=env:qa&filter.!has.{c}=smoke",
        "any.{c}=env,env:qa,qa&filter.gte.statistics$executions$passed=6",
        "!any.{c}=env,env:qa,qa&filter.cnt.name=a&filter.in.status=PASSED");
    String page = "page.size=15&page.sort=startTime,DESC";
    List<String> urls = new ArrayList<>();
    for (String criteria : List.of("compositeAttribute", "attributeKey", "attributeValue")) {
      for (String operator : operators) {
        values.forEach(value -> urls.add(url("/launch", "filter." + operator + "." + criteria + "=" + value, page)));
      }
      others.forEach(filter -> urls.add(url("/launch", "filter." + filter.replace("{c}", criteria), page)));
    }
    for (String filter : List.of("filter.has.compositeAttribute=env:qa", "filter.!has.compositeAttribute=env:qa",
        "filter.any.attributeValue=smoke,qa", "filter.has.attributeKey=env&filter.cnt.attributeKey=build")) {
      for (String sort : List.of("startTime,number,DESC", "name,ASC", "user,DESC", "statistics$executions$failed,DESC",
          "attributeKey,ASC", "attributeValue,DESC&page.sort=attributeKey,DESC")) {
        for (String path : List.of("/launch", "/launch/latest", "/launch/mode")) {
          urls.add(url(path, filter, "page.size=4&page.page=2&page.sort=" + sort));
          urls.add(url(path, filter, "page.size=4&page.sort=" + sort));
        }
      }
    }
    for (String criteria : List.of("compositeAttribute", "compositeSystemAttribute", "levelAttribute", "attributeKey",
        "attributeValue")) {
      List<String> filters = new ArrayList<>();
      operators.forEach(operator -> values.forEach(
          value -> filters.add("filter." + operator + "." + criteria + "=" + value)));
      others.forEach(filter -> filters.add("filter." + filter.replace("{c}", criteria)));
      filters.forEach(filter -> urls.add(url("/item", "filterId=9006&isLatest=false&launchesLimit=50", filter, page)));
      for (String filter : List.of("filter.has.{c}=env:qa", "filter.!has.{c}=env:qa", "filter.any.{c}=smoke,env,qa",
          "filter.has.{c}=env:qa&predefinedFilter.collapsed=true")) {
        String resolved = filter.replace("{c}", criteria);
        for (String sort : List.of("startTime,ASC", "status,ASC", "attributeKey,ASC", "attributeValue,DESC",
            "statistics$executions$failed,DESC", "ticketId,ASC")) {
          urls.add(url("/item/v2", "providerType=launch&launchId=9110", resolved, "page.size=3&page.sort=" + sort));
          urls.add(url("/item", "filterId=9003&isLatest=true&launchesLimit=5", resolved,
              "page.size=5&page.page=2&page.sort=" + sort));
        }
        urls.add(url("/item/statistics", "providerType=launch&launchId=9110", resolved));
        urls.add(url("/item/v2", "providerType=baseline&launchId=9110&baselineLaunchId=9101", resolved, "page.size=7"));
        // the history of an attribute without the system flag is an error
        String withFlag = "filter.!in.name=item 3,item 14&" + resolved;
        urls.add(url("/item/history", "filter.eq.launchId=9110", withFlag, "historyDepth=4&page.size=6"));
        urls.add(url("/item/history", "filterId=9004&isLatest=false&launchesLimit=9", withFlag,
            "historyDepth=4&page.size=6"));
      }
    }
    for (String filter : List.of("filter.!any.ticketId=GOLD-1", "filter.!has.ticketId=GOLD-1,GOLD-2",
        "filter.!ex.ticketId=true", "filter.cnt.ticketId=GOLD-3", "filter.!any.patternName=golden pattern two",
        "filter.ex.patternName=true", "filter.ex.patternName=false", "filter.any.clusterId=9011,9012",
        "filter.!has.clusterId=9011,9012", "filter.ex.clusterId=true", "filter.any.clusterId=text",
        "filter.any.ticketId=GOLD-1&filter.any.patternName=golden pattern one&filter.in.status=FAILED")) {
      for (String sort : List.of("startTime,ASC", "ticketId,DESC", "clusterId,ASC", "patternName,ASC")) {
        urls.add(url("/item", "filter.eq.launchId=9001", filter, "page.size=15&page.sort=" + sort));
        urls.add(url("/item", "filter.eq.launchId=9001", filter, "page.size=2&page.sort=" + sort));
      }
    }
    compareIds("attribute-filters.txt", urls);
  }

  /**
   * Without {@code uniqueBugTable}: its content depends on the order of the rows with the same submit date.
   */
  @Test
  @Sql({"/db/golden/golden-read-fill.sql", "/db/golden/golden-attributes-fill.sql"})
  void widgetsOfAttributeFilters() throws Exception {
    Map<String, String> actual = new LinkedHashMap<>();
    Map<String, String> options = new LinkedHashMap<>();
    options.put("launchStatistics", "");
    options.put("overallStatistics", "\"latest\":true");
    options.put("investigatedTrend", "");
    options.put("casesTrend", "");
    options.put("bugTrend", "");
    options.put("launchesComparisonChart", "");
    options.put("launchesDurationChart", "\"latest\":true");
    options.put("launchesTable", "");
    options.put("notPassed", "");
    options.put("passingRateSummary", "");
    options.put("flakyTestCases", "\"launchNameFilter\":\"attributes\"");
    for (int filterId = 9002; filterId <= 9005; filterId++) {
      for (Map.Entry<String, String> widget : options.entrySet()) {
        String fields = "launchesTable".equals(widget.getKey())
            ? "\"name\",\"number\",\"startTime\",\"attributes\",\"statistics$executions$total\"" : "\"statistics$executions$total\","
            + "\"statistics$executions$failed\",\"statistics$executions$passed\"";
        String body = ("{\"widgetType\":\"%s\",\"filterIds\":[%d],\"contentParameters\":{\"contentFields\":[%s],"
            + "\"itemsCount\":7,\"widgetOptions\":{%s}}}").formatted(widget.getKey(), filterId, fields, widget.getValue());
        actual.put(body, body(call(post(BASE + "/widget/preview").contentType(APPLICATION_JSON).content(body),
            "golden2@example.com", UserRole.USER)));
      }
    }
    compare("attribute-widgets.txt", actual);
  }

  @Test
  void logFilters() throws Exception {
    List<String> filters = List.of(
        "filter.eq.item=1001011",
        "filter.eq.item=1001011&filter.gte.level=ERROR",
        "filter.under.path=1001001.1001002",
        "filter.under.path=1001001.1001002&filter.eq.launchId=9001",
        "filter.under.path=1001001.1001002&filter.gte.level=WARN&filter.cnt.message=golden",
        "filter.eq.status=FAILED",
        "filter.in.status=FAILED,PASSED&filter.eq.launchId=9001",
        "filter.eq.autoAnalyzed=true",
        "filter.ex.binaryContent=true",
        "filter.ex.binaryContent=false&filter.eq.launchId=9002",
        "filter.eq.retryParentId=1001013",
        "filter.eq.retryParentLaunchId=9001",
        "filter.eq.launch=9001",
        "underPath=1001001.1001002.1001013",
        "underPath=1001001.1001002.1001013.1001040",
        "underPath=1001001.1001002.1001011&filter.gte.level=ERROR");
    List<String> urls = new ArrayList<>();
    for (String filter : filters) {
      urls.add(url("/log", filter, "page.sort=logTime,ASC", "page.size=5"));
      urls.add(url("/log", filter, "page.sort=logTime,DESC", "page.size=4&page.page=2"));
    }
    compareIds("log-filters.txt", urls);
  }

  @Test
  void launchJson() throws Exception {
    compareJson("launches.json", List.of(
        url("/launch", "page.size=10&page.sort=startTime,number,DESC"),
        url("/launch/latest", "page.size=10&page.sort=startTime,number,DESC"),
        url("/launch/9001"),
        url("/launch/9005"),
        url("/launch/golden-launch-6"),
        url("/launch/9029"),
        url("/launch/99999"),
        url("/launch/compare", "ids=9001,9002,9003")));
  }

  @Test
  void launchesOfUnknownProject() throws Exception {
    List<String> urls = List.of("/v1/golden-unknown/launch", "/v1/golden-unknown/launch/latest",
        "/v1/golden-unknown/launch/mode", "/v1/golden-empty/launch", "/v1/golden-empty/launch/latest");
    compareJson("unknown-project.json", urls);
    compareJson("unknown-project-admin.json", urls, "golden1@example.com", UserRole.ADMINISTRATOR);
  }

  @Test
  void itemJson() throws Exception {
    List<String> urls = List.of(
        url("/item/v2", "providerType=launch&launchId=9001&page.size=50&page.sort=startTime,ASC"),
        url("/item/v2", "providerType=launch&launchId=9005&page.size=50&page.sort=clusterId,ASC"),
        url("/item/v2", "providerType=launch&launchId=9029"),
        url("/item/v2", "providerType=launch&launchId=99999"),
        url("/item", "filter.eq.launchId=9029"),
        url("/item/1001012"),
        url("/item/1001040"),
        url("/item/1029012"),
        url("/item/items", "ids=1001012,1001013,1001015,1001040,1029012"));
    compareJson("items.json", urls);
    compareJson("items-admin.json", urls, "golden1@example.com", UserRole.ADMINISTRATOR);
  }

  @Test
  void historyJson() throws Exception {
    String parent = "filter.eq.parentId=1009002&filter.eq.launchId=9009";
    String defaultLaunch = "filter.eq.parentId=1010002&filter.eq.launchId=9010";
    List<String> urls = List.of(
        url("/item/history", defaultLaunch, "historyDepth=5&type=line&page.size=20"),
        url("/item/history", defaultLaunch, "historyDepth=5&page.size=20"),
        url("/item/history", defaultLaunch, "historyDepth=3&page.size=2&page.page=2"),
        url("/item/history", defaultLaunch, "historyDepth=1&page.size=3"),
        url("/item/history", parent, "historyDepth=5&page.size=20"));
    compareJson("history.json", urls);
  }

  @Test
  void historyIds() throws Exception {
    List<String> scopes = List.of(
        "filter.eq.launchId=9010",
        "filter.eq.launchId=9010&type=line",
        "filter.eq.launchId=9025&filter.in.status=FAILED",
        "filter.eq.launchId=9025&filter.in.status=FAILED&type=line",
        "filter.eq.launchId=9010&filter.has.compositeAttribute=feature:f1",
        "filter.eq.launchId=9010&filter.gte.statistics$executions$failed=1",
        "filter.eq.launchId=9010&filter.in.type=SUITE,TEST",
        "filter.eq.parentId=1010001&filter.eq.launchId=9010&filter.eq.hasChildren=false",
        "filter.eq.parentId=1010001&filter.eq.launchId=9010&filter.eq.hasChildren=false&type=line",
        "filter.eq.id=1010015",
        "filter.eq.id=1010015&type=line",
        "filter.eq.id=1020040",
        "filterId=9001&isLatest=false&launchesLimit=10",
        "filterId=9001&isLatest=true&launchesLimit=10",
        "filterId=9002&isLatest=true&launchesLimit=10",
        "filterId=9001&isLatest=true&launchesLimit=10&type=comparing",
        "filterId=9001&isLatest=false&launchesLimit=10&type=line&filter.eq.launchId=9010",
        "filter.eq.launchId=9028",
        "filter.eq.launchId=9027",
        "filter.eq.launchId=9029");
    List<String> sorts = List.of("", "page.sort=startTime,DESC", "page.sort=status,ASC", "page.sort=name,DESC",
        "page.sort=statistics$executions$failed,DESC");
    List<String> urls = new ArrayList<>();
    for (String scope : scopes) {
      for (String sort : sorts) {
        urls.add(url("/item/history", scope, sort, "historyDepth=4&page.size=6"));
      }
      urls.add(url("/item/history", scope, "historyDepth=29&page.size=3&page.page=2"));
      urls.add(url("/item/history", scope, "historyDepth=1&page.size=4"));
    }
    compareIds("history-ids.txt", urls);
  }

  /**
   * The endpoint groups the history by unique id only with the {@code rp.environment.variable.history.old} option. In the
   * test data each unique id has its own hash, so both groupings give the same items.
   */
  @Test
  void historyByUniqueIdIsTheSameAsByHash() {
    Filter filter = new Filter(TestItem.class, new ArrayList<>(List.of(
        FilterCondition.builder().eq(CRITERIA_LAUNCH_ID, "9010").build(),
        FilterCondition.builder().eq(CRITERIA_HAS_STATS, "true").build())));
    PageRequest page = PageRequest.of(0, 20, Sort.by(CRITERIA_START_TIME));

    List<List<Long>> byHash = itemIds(
        testItemRepository.loadItemsHistoryPage(filter, page, 9001L, "an Alpha suite", 5, true));
    List<List<Long>> byUniqueId = itemIds(
        testItemRepository.loadItemsHistoryPage(filter, page, 9001L, "an Alpha suite", 5, false));

    assertEquals(15, byHash.size());
    assertEquals(byHash, byUniqueId);
  }

  private static List<List<Long>> itemIds(Page<TestItemHistory> histories) {
    return histories.getContent().stream().map(TestItemHistory::getItemIds).toList();
  }

  @Test
  void projectJson() throws Exception {
    List<String> urls = List.of(
        "/v1/project/golden",
        "/v1/project/golden/users?page.size=20&page.sort=fullName,ASC",
        "/v1/project/golden/users?page.size=3&page.page=2&page.sort=fullName,DESC",
        "/v1/project/golden-empty/users?page.size=20&page.sort=fullName,ASC",
        "/v1/project/golden-empty");
    compareJson("project.json", urls);
    compareJson("project-manager.json", urls, "golden3@example.com", UserRole.USER);
  }

  @Test
  void logJson() throws Exception {
    List<String> urls = new ArrayList<>();
    for (long item : List.of(1001011L, 1001012L, 1001013L, 1001040L, 1001050L, 1001052L, 1002011L, 1006011L, 1001002L)) {
      urls.add(url("/log/nested/" + item, "page.size=50&page.sort=logTime,ASC"));
      urls.add(url("/log/nested/" + item, "page.size=3&page.page=2&page.sort=logTime,DESC"));
      urls.add(url("/log/nested/" + item, "page.size=50&page.sort=logTime,ASC&filter.gte.level=ERROR"));
      urls.add(url("/log/nested/" + item, "page.size=50&page.page=3&page.sort=logTime,ASC"));
      for (String flags : List.of("", "excludePassedLogs=true", "filter.in.status=FAILED,PASSED")) {
        urls.add(url("/log/nested/" + item, flags, "page.size=5&page.sort=logTime,ASC"));
        urls.add(url("/log/locations/" + item, flags, "page.size=3&page.sort=logTime,ASC", "excludeLogContent=true"));
        urls.add(url("/log/locations/" + item, flags, "page.size=4&page.sort=logTime,DESC",
            "filter.gte.level=WARN&excludeLogContent=true"));
        urls.add(url("/log/locations/search/" + item, flags, "page.size=4&page.sort=logTime,ASC",
            "filter.cnt.message=golden&excludeLogContent=true"));
        urls.add(url("/log/locations/search/" + item, flags, "page.size=2&page.page=2&page.sort=logTime,DESC",
            "filter.cnt.message=failure&filter.gte.level=INFO&excludeLogContent=true"));
      }
      urls.add(url("/log/locations/" + item, "page.size=20&page.sort=logTime,ASC"));
      urls.add(url("/log/locations/" + item, "page.size=3&page.sort=logTime,ASC", "filter.cnt.message=golden"));
    }
    urls.add(url("/log/locations/99999"));
    urls.add(url("/log/locations/search/1029011", "filter.cnt.message=golden"));
    urls.add(url("/log/nested/1029011"));
    compareJson("logs.json", urls);
  }

  @Test
  void logsUnderJson() throws Exception {
    Map<String, String> actual = new LinkedHashMap<>();
    for (String body : List.of(
        "{\"itemIds\":[1001011,1001012,1001002],\"logLevel\":\"ERROR\"}",
        "{\"itemIds\":[1001013,1001040],\"logLevel\":\"TRACE\"}")) {
      actual.put(body, body(call(post(BASE + "/log/under").contentType(APPLICATION_JSON).content(body),
          "golden2@example.com", UserRole.USER)));
    }
    compare("logs-under.json", actual);
  }

  private static String url(String path, String... params) {
    List<String> present = new ArrayList<>();
    for (String param : params) {
      if (!param.isEmpty()) {
        present.add(param);
      }
    }
    return BASE + path + (present.isEmpty() ? "" : "?" + String.join("&", present));
  }

  private void compareIds(String file, List<String> urls) throws Exception {
    Map<String, String> actual = new LinkedHashMap<>();
    for (String url : urls) {
      MockHttpServletResponse response = call(get(uri(url)), "golden2@example.com", UserRole.USER);
      actual.put(url, response.getStatus() + " " + ids(response));
    }
    compare(file, actual);
  }

  private void compareJson(String file, List<String> urls) throws Exception {
    compareJson(file, urls, "golden2@example.com", UserRole.USER);
  }

  private void compareJson(String file, List<String> urls, String login, UserRole role) throws Exception {
    Map<String, String> actual = new LinkedHashMap<>();
    for (String url : urls) {
      actual.put(url, body(call(get(uri(url)), login, role)));
    }
    compare(file, actual);
  }

  private static URI uri(String url) {
    return UriComponentsBuilder.fromUriString(url).build().encode().toUri();
  }

  /**
   * Runs one request on an empty persistence context. A failed statement aborts the transaction of the test, so each
   * request runs behind its own savepoint.
   */
  private MockHttpServletResponse call(MockHttpServletRequestBuilder request, String login, UserRole role)
      throws Exception {
    entityManager.clear();
    jdbcTemplate.execute("SAVEPOINT golden");
    try {
      return mockMvc.perform(request.with(token(oAuthHelper.createAccessToken(login, "erebus", role)))).andReturn()
          .getResponse();
    } finally {
      jdbcTemplate.execute("ROLLBACK TO SAVEPOINT golden");
    }
  }

  private String ids(MockHttpServletResponse response) throws IOException {
    JsonNode json = jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    if (response.getStatus() != 200) {
      return "errorCode " + json.path("errorCode").asInt();
    }
    if (!json.has("content")) {
      return json.toString();
    }
    List<String> ids = new ArrayList<>();
    for (JsonNode element : json.get("content")) {
      if (element.has("groupingField")) {
        List<String> resources = new ArrayList<>();
        element.get("resources").forEach(resource -> resources.add(resource.get("id").toString()));
        ids.add(element.get("groupingField").asString() + resources);
      } else {
        ids.add(element.get("id").toString());
      }
    }
    return "total " + json.get("page").get("totalElements") + " " + ids;
  }

  private String body(MockHttpServletResponse response) throws IOException {
    JsonNode json = jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    if (response.getStatus() != 200) {
      return response.getStatus() + " errorCode " + json.path("errorCode").asInt();
    }
    sortUnordered(json);
    return response.getStatus() + " " + json;
  }

  /**
   * The members of a project and the attributes of a launch are taken from hash sets of entities, their order changes
   * from one start of the application to another. The query of a widget does not order the attributes of a launch. The query of an item page does not order the parameters of an item,
   * their order changes with the query plan.
   */
  private static void sortUnordered(JsonNode json) {
    if ((json.has("launchType") || json.has("values")) && json.get("attributes") instanceof ArrayNode attributes) {
      sort(attributes);
    }
    if (json.has("projectKey") && json.get("users") instanceof ArrayNode users) {
      sort(users);
    }
    if (json.has("parameters") && json.get("parameters") instanceof ArrayNode parameters) {
      sort(parameters);
    }
    if (!json.has("groupingField")) {
      json.forEach(ReadEndpointsGoldenTest::sortUnordered);
    }
  }

  private static void sort(ArrayNode array) {
    List<JsonNode> elements = new ArrayList<>();
    array.forEach(elements::add);
    elements.sort(Comparator.comparing(JsonNode::toString));
    array.removeAll();
    array.addAll(elements);
  }

  /**
   * The order of the fields in a JSON object has no meaning, the order of the elements in an array has. The exception
   * is {@code /item/items}: its query has no ORDER BY, the order of the items changes with the query plan.
   */
  private boolean isSame(String request, String expected, String actual) {
    if (actual.equals(expected)) {
      return true;
    }
    if (request.contains("/item/items?") && expected != null && expected.startsWith("200 [")
        && actual.startsWith("200 [")) {
      return sortedElements(expected).equals(sortedElements(actual));
    }
    return expected != null && expected.startsWith("200 {") && actual.startsWith("200 {")
        && jsonMapper.readTree(expected.substring(4)).equals(jsonMapper.readTree(actual.substring(4)));
  }

  private JsonNode sortedElements(String answer) {
    ArrayNode elements = (ArrayNode) jsonMapper.readTree(answer.substring(4));
    sort(elements);
    return elements;
  }

  private void compare(String file, Map<String, String> actual) throws IOException {
    Path path = GOLDEN_DIR.resolve(file);
    if (RECORD) {
      List<String> lines = new ArrayList<>();
      actual.forEach((request, answer) -> {
        lines.add(request);
        lines.add(answer);
      });
      Files.createDirectories(GOLDEN_DIR);
      Files.write(path, lines);
      return;
    }
    List<String> lines = Files.readAllLines(path);
    Map<String, String> expected = new LinkedHashMap<>();
    for (int i = 0; i < lines.size(); i += 2) {
      expected.put(lines.get(i), lines.get(i + 1));
    }
    List<String> differences = new ArrayList<>();
    actual.forEach((request, answer) -> {
      if (!isSame(request, expected.get(request), answer)) {
        differences.add(request + "\n  expected: " + expected.get(request) + "\n  actual:   " + answer);
      }
    });
    assertEquals(expected.keySet(), actual.keySet());
    assertEquals(List.of(), differences, () -> differences.size() + " answers differ in " + file + ":\n"
        + String.join("\n", differences));
  }
}
