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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Checks that the application context uses {@link RequestMappingConfiguration}, and compares the lookup on the mappings
 * really registered there, including those of Spring Boot and springdoc.
 */
class RequestMappingConfigurationTest extends BaseMvcTest {

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mapping;

  @Autowired
  private ApplicationContext context;

  @Test
  void registeredMappingsAreHandledAsByStockMapping() {
    assertInstanceOf(IndexedRequestMappingHandlerMapping.class, mapping);
    HandlerMappingComparator comparator = new HandlerMappingComparator(mapping, context);

    comparator.compareAll();

    assertTrue(comparator.differences().isEmpty(), () -> comparator.differences().size() + " differences:\n"
        + comparator.differences().stream().limit(10).collect(Collectors.joining("\n")));
  }
}
