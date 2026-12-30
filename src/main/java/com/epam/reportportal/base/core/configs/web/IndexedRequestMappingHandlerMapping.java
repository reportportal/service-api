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

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.springframework.http.server.PathContainer;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * {@link RequestMappingHandlerMapping} that does not check every registered mapping for a URL with path variables.
 *
 * <p>The stock implementation finds a handler by a map lookup only for URLs without variables. For all others, such as
 * {@code /v1/{projectKey}/item/{id}}, it evaluates the conditions of all mappings of the application. Here a
 * {@link RequestMappingIndex} selects the few mappings that fit the HTTP method and the path, and the framework checks
 * only those.
 *
 * <p>The index decides only the clear case: exactly one mapping matches the request. Everything else goes to the stock
 * lookup: several matches, no match (404, 405, 406, 415 and other errors), HEAD, OPTIONS, CORS preflight and unusual
 * paths.
 */
public class IndexedRequestMappingHandlerMapping extends RequestMappingHandlerMapping {

  /**
   * Published under the read lock of the mapping registry, reset after each change of the registry.
   */
  private volatile Lookup lookup;

  @Override
  public void registerMapping(RequestMappingInfo mapping, Object handler, Method method) {
    try {
      super.registerMapping(mapping, handler, method);
    } finally {
      lookup = null;
    }
  }

  @Override
  public void unregisterMapping(RequestMappingInfo mapping) {
    try {
      super.unregisterMapping(mapping);
    } finally {
      lookup = null;
    }
  }

  @Override
  protected void registerHandlerMethod(Object handler, Method method, RequestMappingInfo mapping) {
    try {
      super.registerHandlerMethod(handler, method, mapping);
    } finally {
      lookup = null;
    }
  }

  /**
   * Called by the framework with the read lock of the mapping registry held.
   */
  @Override
  protected HandlerMethod lookupHandlerMethod(String lookupPath, HttpServletRequest request) throws Exception {
    Lookup current = getLookup();
    List<RequestMappingInfo> candidates = findCandidates(current, request);
    RequestMappingInfo mapping = null;
    RequestMappingInfo match = null;
    for (RequestMappingInfo candidate : candidates) {
      RequestMappingInfo candidateMatch = getMatchingMapping(candidate, request);
      if (candidateMatch != null) {
        if (match != null) {
          return super.lookupHandlerMethod(lookupPath, request);
        }
        mapping = candidate;
        match = candidateMatch;
      }
    }
    if (match == null) {
      return super.lookupHandlerMethod(lookupPath, request);
    }
    // the same steps as in the stock lookup for a single match
    HandlerMethod handlerMethod = current.handlerMethods().get(mapping);
    request.setAttribute(BEST_MATCHING_HANDLER_ATTRIBUTE, handlerMethod);
    handleMatch(match, lookupPath, request);
    return handlerMethod;
  }

  private List<RequestMappingInfo> findCandidates(Lookup current, HttpServletRequest request) {
    if (current.index() == null) {
      return List.of();
    }
    PathContainer path = ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
    List<RequestMappingInfo> candidates = current.index().findCandidates(request.getMethod(), path);
    return candidates == null ? List.of() : candidates;
  }

  private Lookup getLookup() {
    Lookup current = lookup;
    if (current == null) {
      Map<RequestMappingInfo, HandlerMethod> handlerMethods = getHandlerMethods();
      current = new Lookup(handlerMethods,
          isIndexSupported(getPatternParser()) ? new RequestMappingIndex(handlerMethods.keySet()) : null);
      lookup = current;
    }
    return current;
  }

  private static boolean isIndexSupported(PathPatternParser parser) {
    return parser != null && parser.isCaseSensitive()
        && parser.getPathOptions() == PathContainer.Options.HTTP_PATH;
  }

  /**
   * Snapshot of the mapping registry.
   *
   * @param handlerMethods registered handler methods
   * @param index          index of the mappings, {@code null} if the path matching options are not supported
   */
  private record Lookup(Map<RequestMappingInfo, HandlerMethod> handlerMethods, RequestMappingIndex index) {

  }
}
