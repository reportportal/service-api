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

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.core.tms.service.TmsAddTestCasesLimits;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TmsLimitsInfoContributorTest {

  @Test
  void contributesBothLimitsAsIntegersUnderServerSettings() {
    var contributor = new TmsLimitsInfoContributor(new TmsAddTestCasesLimits(50000, 10000));

    assertEquals(Map.of("result", Map.of(
            "tms.add-by-folder.max-test-cases.plan", 50000,
            "tms.add-by-folder.max-test-cases.launch", 10000)),
        contributor.contribute());
  }
}
