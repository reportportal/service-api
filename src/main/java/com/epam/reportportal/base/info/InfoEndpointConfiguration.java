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

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.autoconfigure.endpoint.condition.ConditionalOnAvailableEndpoint;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the {@code /info} web extension whenever the info endpoint itself is available.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnAvailableEndpoint(endpoint = InfoEndpoint.class)
public class InfoEndpointConfiguration {

  /**
   * @param infoEndpoint     the info endpoint with every contributor
   * @param infoContributors every info contributor, in the order the info endpoint uses them
   * @return the web extension serving the full info to authenticated and the subset to anonymous callers
   */
  @Bean
  public InfoEndpointWebExtension infoEndpointWebExtension(InfoEndpoint infoEndpoint,
      ObjectProvider<InfoContributor> infoContributors) {
    return new InfoEndpointWebExtension(infoEndpoint,
        new InfoEndpoint(anonymousContributors(infoContributors.orderedStream().toList())));
  }

  /**
   * The contributors run for anonymous callers: all but the {@link AuthenticatedInfoOnly} ones, at both levels (info
   * contributors and the extension contributors gathered by {@link InfoContributorComposite}).
   */
  static List<InfoContributor> anonymousContributors(List<InfoContributor> contributors) {
    return contributors.stream()
        .filter(contributor -> !(contributor instanceof AuthenticatedInfoOnly))
        .map(contributor -> contributor instanceof InfoContributorComposite composite
            ? composite.without(AuthenticatedInfoOnly.class) : contributor)
        .toList();
  }
}
