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

package com.epam.reportportal.base.core.tms.sync.connector.jira;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.base.infrastructure.net.OutboundAddressGuard;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The TMS-sync Jira client must refuse to contact private/internal hosts (SSRF) before any
 * connection is made.
 */
class JiraHttpClientSsrfTest {

  private final JiraHttpClient client = new JiraHttpClient(
      0, 1, 1, "500", new OutboundAddressGuard("", true));
  private final JiraHttpClient defaultClient = new JiraHttpClient(
      0, 1, 1, "500", new OutboundAddressGuard("", false));

  @ParameterizedTest
  @ValueSource(strings = {
      "https://127.0.0.1/rest/api/2/myself",
      "https://169.254.169.254/latest/meta-data/",
      "https://10.0.0.5",
      "https://192.168.0.1:8080"
  })
  void getRejectsPrivateTargets(String url) {
    assertThrows(ReportPortalException.class,
        () -> client.get(url, "Bearer x", "rest/api/2/myself"));
  }

  @Test
  void defaultModeStillRejectsCloudMetadata() {
    assertThrows(ReportPortalException.class,
        () -> defaultClient.get("https://169.254.169.254/latest/meta-data/", "Bearer x", "x"));
  }

  @Test
  void postRejectsPrivateTarget() {
    assertThrows(ReportPortalException.class,
        () -> client.post("https://127.0.0.1", "Bearer x", "rest/api/2/issue", "{}"));
  }
}
