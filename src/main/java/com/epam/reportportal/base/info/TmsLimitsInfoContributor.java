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

package com.epam.reportportal.base.info;

import com.epam.reportportal.base.core.tms.service.TmsAddTestCasesLimits;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Publishes the effective limits on test cases added per request, so the UI checks a selection
 * against the server configuration instead of a hard-coded number. The values are integers under
 * {@code extensions.result}, next to the server settings; like the other server settings that are
 * not allow-listed in {@link AnonymousInfo}, they are shown to authenticated callers only.
 */
@Component
@RequiredArgsConstructor
public class TmsLimitsInfoContributor implements ExtensionContributor {

  static final String SERVER_SETTINGS_KEY = "result";
  static final String TEST_PLAN_MAX_TEST_CASES_KEY = "tms.add-by-folder.max-test-cases.plan";
  static final String LAUNCH_MAX_TEST_CASES_KEY = "tms.add-by-folder.max-test-cases.launch";

  private final TmsAddTestCasesLimits limits;

  @Override
  public Map<String, ?> contribute() {
    return Map.of(SERVER_SETTINGS_KEY, Map.of(
        TEST_PLAN_MAX_TEST_CASES_KEY, limits.getTestPlanMaxTestCases(),
        LAUNCH_MAX_TEST_CASES_KEY, limits.getLaunchMaxTestCases()));
  }
}
