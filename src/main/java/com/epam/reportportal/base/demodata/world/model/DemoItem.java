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

package com.epam.reportportal.base.demodata.world.model;

import java.util.List;

/**
 * One test item of a launch file. Items are listed in creation order: a parent always comes before its children and an
 * original before its retries.
 *
 * @param ref           local reference {@code i0..in}, unique in the launch file
 * @param parent        ref of the parent item, {@code null} for a root item
 * @param type          item type ({@code SUITE}, {@code TEST}, {@code STEP}, ...)
 * @param name          item name
 * @param description   markdown description, may hold {@code ${case:KEY}} placeholders
 * @param attributes    item attributes
 * @param hasStats      {@code false} for a nested step
 * @param retry         {@code true} when the item is a retry
 * @param retryOf       ref of the item this one retries, or {@code null}
 * @param codeRef       code reference, or {@code null}
 * @param testCaseId    test case id, or {@code null}
 * @param status        lower-case status of a step ({@code passed}, {@code failed}, {@code skipped}); {@code null}
 *                      for containers, whose status the server computes
 * @param startOffsetMs start time, milliseconds from T0
 * @param endOffsetMs   end time, milliseconds from T0
 * @param issue         the defect decision, or {@code null} (a failed item stays To Investigate)
 * @param logs          logs of the item
 */
public record DemoItem(String ref, String parent, String type, String name, String description,
                       List<DemoAttribute> attributes, boolean hasStats, boolean retry, String retryOf,
                       String codeRef, String testCaseId, String status, long startOffsetMs, long endOffsetMs,
                       DemoIssue issue, List<DemoLogEntry> logs) {

}
