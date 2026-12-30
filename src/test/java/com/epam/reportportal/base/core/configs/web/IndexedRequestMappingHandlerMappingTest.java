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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.server.PathContainer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.util.ClassUtils;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Compares {@link IndexedRequestMappingHandlerMapping} with the stock lookup on all controllers of the application. The
 * controllers are found on the classpath and replaced with mocks, so no database is needed.
 */
class IndexedRequestMappingHandlerMappingTest {

  private static GenericApplicationContext context;
  private static IndexedRequestMappingHandlerMapping mapping;

  @BeforeAll
  static void registerControllers() {
    context = new GenericApplicationContext();
    ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
      @Override
      protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
        return definition.getMetadata().isIndependent() && !definition.getMetadata().isInterface();
      }
    };
    scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
    scanner.findCandidateComponents("com.epam.reportportal").forEach(definition -> {
      Class<?> type = ClassUtils.resolveClassName(definition.getBeanClassName(), null);
      registerMock(type);
    });
    context.refresh();
    mapping = new IndexedRequestMappingHandlerMapping();
    mapping.setApplicationContext(context);
    mapping.afterPropertiesSet();
  }

  private static <T> void registerMock(Class<T> type) {
    RootBeanDefinition definition = new RootBeanDefinition(type, () -> Mockito.mock(type));
    definition.setLazyInit(true);
    definition.setAutowireMode(RootBeanDefinition.AUTOWIRE_NO);
    context.registerBeanDefinition(type.getName(), definition);
  }

  @Test
  void allControllersAreHandledAsByStockMapping() {
    HandlerMappingComparator comparator = new HandlerMappingComparator(mapping, context);

    comparator.compareAll();

    assertTrue(mapping.getHandlerMethods().size() > 300, "controllers are not registered");
    assertTrue(comparator.handled() > 10_000 && comparator.errors() > 10_000, "comparison covers too little");
    assertTrue(comparator.differences().isEmpty(), () -> comparator.differences().size() + " differences:\n"
        + comparator.differences().stream().limit(10).collect(Collectors.joining("\n")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/v1/default_personal/item/1", "/v1/default_personal/launch/1", "/v1/default_personal/log/1"})
  void indexSelectsFewCandidates(String url) {
    RequestMappingIndex index = new RequestMappingIndex(mapping.getHandlerMethods().keySet());

    List<RequestMappingInfo> candidates = index.findCandidates("GET", PathContainer.parsePath(url));

    assertNotNull(candidates);
    assertTrue(!candidates.isEmpty() && candidates.size() < 10, () -> "candidates: " + candidates);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "/", "/a/", "//a", "/a//b", "/a/;x=1"})
  void unusualPathIsLeftToStockLookup(String path) {
    assertNull(new RequestMappingIndex(List.of()).findCandidates("GET", PathContainer.parsePath(path)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"HEAD", "OPTIONS", "TRACE", "get"})
  void unusualMethodIsLeftToStockLookup(String method) {
    assertNull(new RequestMappingIndex(List.of()).findCandidates(method, PathContainer.parsePath("/a")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/a/**", "/a/*", "/a/{*rest}", "/a/{id:\\d+}", "/a/x?z", "/a/pre-{id}", "/a/", ""})
  void unusualPatternIsAlwaysCandidate(String pattern) {
    RequestMappingInfo info = RequestMappingInfo.paths(pattern).options(mapping.getBuilderConfiguration()).build();

    RequestMappingIndex index = new RequestMappingIndex(List.of(info));

    assertEquals(List.of(info), index.findCandidates("GET", PathContainer.parsePath("/something/else")));
  }

  @Test
  void mappingWithSeveralMatchingPatternsIsReturnedOnce() {
    RequestMappingInfo info = RequestMappingInfo.paths("/a/{id}", "/{name}/b")
        .options(mapping.getBuilderConfiguration()).build();

    RequestMappingIndex index = new RequestMappingIndex(List.of(info));

    assertEquals(List.of(info), index.findCandidates("GET", PathContainer.parsePath("/a/b")));
    assertEquals(List.of(), index.findCandidates("GET", PathContainer.parsePath("/b/c")));
  }

  @Test
  void mappingsChangedAtRuntimeAreVisible() throws Exception {
    IndexedRequestMappingHandlerMapping dynamic = new IndexedRequestMappingHandlerMapping();
    dynamic.setApplicationContext(context);
    Method method = Object.class.getMethod("toString");
    RequestMappingInfo first = info(dynamic, "/dynamic/{id}");
    RequestMappingInfo second = info(dynamic, "/dynamic/{id}/child");

    dynamic.registerMapping(first, new Object(), method);
    assertNotNull(getHandler(dynamic, "GET", "/dynamic/1"));
    assertNull(getHandler(dynamic, "GET", "/dynamic/1/child"));

    dynamic.registerMapping(second, new Object(), method);
    assertNotNull(getHandler(dynamic, "GET", "/dynamic/1/child"));
    assertThrows(HttpRequestMethodNotSupportedException.class, () -> getHandler(dynamic, "POST", "/dynamic/1"));

    dynamic.unregisterMapping(first);
    assertNull(getHandler(dynamic, "GET", "/dynamic/1"));
  }

  private static RequestMappingInfo info(RequestMappingHandlerMapping target, String path) {
    return RequestMappingInfo.paths(path).methods(RequestMethod.GET).options(target.getBuilderConfiguration()).build();
  }

  private static HandlerExecutionChain getHandler(RequestMappingHandlerMapping target, String method, String url)
      throws Exception {
    return target.getHandler(new MockHttpServletRequest(method, url));
  }
}
