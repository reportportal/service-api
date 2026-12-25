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
 * An entry of the ticket registry {@code tickets.json}.
 *
 * @param key    ticket key, the reference used by issues and TMS results
 * @param title  ticket title
 * @param url    ticket URL
 * @param tests  test keys the ticket is about
 * @param opened night the ticket was opened
 * @param fixed  night the ticket was fixed, or {@code null}
 * @param prs        pull requests of the fix
 * @param btsUrl     URL of the tracker, or {@code null} in exports that do not carry it yet
 * @param btsProject project of the tracker, or {@code null} in exports that do not carry it yet
 */
public record DemoTicket(String key, String title, String url, List<String> tests, String opened, String fixed,
                         List<String> prs, String btsUrl, String btsProject) {

}
