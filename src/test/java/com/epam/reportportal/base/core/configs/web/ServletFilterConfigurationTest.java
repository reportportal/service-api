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
 *
 */

package com.epam.reportportal.base.core.configs.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;

/**
 * Checks the filters of the application context.
 */
class ServletFilterConfigurationTest extends BaseMvcTest {

  @Autowired
  private ApplicationContext context;

  @Test
  void resourceUrlEncodingFilterIsSwitchedOff() {
    List<FilterRegistrationBean> registrations = context.getBeansOfType(FilterRegistrationBean.class).values().stream()
        .filter(registration -> registration.getFilter() instanceof ResourceUrlEncodingFilter)
        .toList();

    assertFalse(registrations.isEmpty());
    assertTrue(registrations.stream().noneMatch(FilterRegistrationBean::isEnabled));
    assertTrue(context.getBeansOfType(ResourceUrlEncodingFilter.class).isEmpty());
  }
}
