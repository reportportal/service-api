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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Expands the field shorthand of the export's widgets into content field names, exactly like the kit's
 * {@code rp_dashboards.resolve_fields}:
 * <ul>
 *   <li>{@code @executions}: total, passed, failed, skipped executions;</li>
 *   <li>{@code @defect_totals}: the total of each defect group;</li>
 *   <li>{@code @defect_subtypes} and {@code defects.<group>.*}: the built-in sub-type of each group (or of one group)
 *   followed by the project's other sub-types of that group, by locator;</li>
 *   <li>{@code executions.<x>}, {@code defects.<group>.total}, {@code defects.<group>.default} (the built-in
 *   sub-type), {@code defects.<group>.@<long name>} (a sub-type of the project),
 *   {@code defects.<group>.<locator>};</li>
 *   <li>anything else is a content field name already.</li>
 * </ul>
 * Duplicates are dropped, the first position wins.
 */
public final class DemoWidgetFields {

  /**
   * Defect groups in the order the kit lists them.
   */
  public static final List<String> GROUPS = List.of("product_bug", "automation_bug", "system_issue", "no_defect",
      "to_investigate");

  /**
   * Locator of the built-in sub-type of each group.
   */
  public static final Map<String, String> BUILT_IN = Map.of("product_bug", "pb001", "automation_bug", "ab001",
      "system_issue", "si001", "no_defect", "nd001", "to_investigate", "ti001");

  private static final String EXECUTIONS = "statistics$executions$";
  private static final String DEFECTS = "statistics$defects$";

  private DemoWidgetFields() {
  }

  /**
   * @param fields   the widget's fields as exported
   * @param subtypes group ({@code product_bug}, ...) to the project's sub-types of it: long name to locator
   * @return content field names
   * @throws IllegalArgumentException for an unknown group or sub-type
   */
  public static List<String> resolve(List<String> fields, Map<String, Map<String, String>> subtypes) {
    Set<String> result = new LinkedHashSet<>();
    for (String field : fields) {
      if ("@executions".equals(field)) {
        List.of("total", "passed", "failed", "skipped").forEach(x -> result.add(EXECUTIONS + x));
      } else if ("@defect_totals".equals(field)) {
        GROUPS.forEach(g -> result.add(DEFECTS + g + "$total"));
      } else if ("@defect_subtypes".equals(field) || field.startsWith("defects.") && field.endsWith(".*")) {
        List<String> groups = field.startsWith("@") ? GROUPS : List.of(group(field, field.split("\\.")[1]));
        groups.forEach(group -> addSubtypes(group, subtypes, result));
      } else if (field.startsWith("executions.")) {
        result.add(EXECUTIONS + field.substring("executions.".length()));
      } else if (field.startsWith("defects.")) {
        result.add(defectField(field, subtypes));
      } else {
        result.add(field);
      }
    }
    return List.copyOf(result);
  }

  /**
   * The built-in sub-type of the group, then the project's other sub-types of it, by locator.
   */
  private static void addSubtypes(String group, Map<String, Map<String, String>> subtypes, Set<String> result) {
    List<String> locators = new ArrayList<>(subtypes.getOrDefault(group, Map.of()).values());
    locators.sort(null);
    result.add(DEFECTS + group + "$" + BUILT_IN.get(group));
    locators.stream().filter(l -> !l.equals(BUILT_IN.get(group))).forEach(l -> result.add(DEFECTS + group + "$" + l));
  }

  /**
   * {@code defects.<group>.<total|default|@long name|locator>}.
   */
  private static String defectField(String field, Map<String, Map<String, String>> subtypes) {
    String[] parts = field.split("\\.", 3);
    if (parts.length != 3) {
      throw new IllegalArgumentException("Bad defect field '" + field + "'");
    }
    String group = group(field, parts[1]);
    String leaf = parts[2];
    String locator = switch (leaf) {
      case "total" -> "total";
      case "default" -> BUILT_IN.get(group);
      default -> leaf.startsWith("@") ? subtype(group, leaf.substring(1), subtypes) : leaf;
    };
    return DEFECTS + group + "$" + locator;
  }

  private static String subtype(String group, String longName, Map<String, Map<String, String>> subtypes) {
    String locator = subtypes.getOrDefault(group, Map.of()).get(longName);
    if (locator == null) {
      throw new IllegalArgumentException("Defect sub-type '" + longName + "' not found in " + group);
    }
    return locator;
  }

  private static String group(String field, String group) {
    if (!GROUPS.contains(group)) {
      throw new IllegalArgumentException("Bad defect field '" + field + "': unknown group '" + group + "'");
    }
    return group;
  }
}
