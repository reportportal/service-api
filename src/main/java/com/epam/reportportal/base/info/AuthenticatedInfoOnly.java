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

/**
 * Marks an {@code /info} contributor ({@link org.springframework.boot.actuate.info.InfoContributor} or
 * {@link ExtensionContributor}) whose output is never part of {@link AnonymousInfo} and that is costly to run, for
 * example because it calls another service. {@link InfoEndpointWebExtension} does not run it for anonymous callers, so
 * an anonymous {@code /info} request causes no outbound call.
 */
public interface AuthenticatedInfoOnly {

}
