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

package com.epam.reportportal.base.core.tms.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limits on the number of test cases one request may add, per target. Adding to a test plan only
 * links rows and stays cheap at tens of thousands of cases; adding to a manual launch creates test
 * items, nested steps and executions for every case, so its limit is much lower.
 */
@Component
public class TmsAddTestCasesLimits {

  private final int testPlanMaxTestCases;
  private final int launchMaxTestCases;

  /**
   * Creates the limits from {@code rp.tms.add-by-folder.max-test-cases.plan} and {@code .launch}.
   *
   * @param testPlanMaxTestCases maximum test cases per request added to a test plan
   * @param launchMaxTestCases   maximum test cases per request added to a manual launch
   */
  public TmsAddTestCasesLimits(
      @Value("${rp.tms.add-by-folder.max-test-cases.plan:50000}") int testPlanMaxTestCases,
      @Value("${rp.tms.add-by-folder.max-test-cases.launch:5000}") int launchMaxTestCases) {
    this.testPlanMaxTestCases = testPlanMaxTestCases;
    this.launchMaxTestCases = launchMaxTestCases;
  }

  /**
   * Returns the maximum number of test cases one request may add to a test plan.
   *
   * @return the test plan limit
   */
  public int getTestPlanMaxTestCases() {
    return testPlanMaxTestCases;
  }

  /**
   * Returns the maximum number of test cases one request may add to a manual launch.
   *
   * @return the launch limit
   */
  public int getLaunchMaxTestCases() {
    return launchMaxTestCases;
  }
}
