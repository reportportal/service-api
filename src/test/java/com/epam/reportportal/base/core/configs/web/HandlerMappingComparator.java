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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;

/**
 * Sends the same requests to a handler mapping and to a stock {@link RequestMappingHandlerMapping} with the same
 * registrations and describes the differences.
 */
final class HandlerMappingComparator {

  private static final List<String> METHODS =
      List.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "TRACE", "UNKNOWN", "get");
  private static final List<String> CONTENT_TYPES =
      List.of("", "application/json", "multipart/form-data; boundary=x", "text/plain", "broken");
  private static final List<String> ACCEPT_TYPES =
      List.of("", "application/json", "application/json;q=0.5, text/plain", "application/xml", "broken");
  private static final List<String> ATTRIBUTES = List.of(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
      HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE, HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE,
      HandlerMapping.MATRIX_VARIABLES_ATTRIBUTE, HandlerMapping.PRODUCIBLE_MEDIA_TYPES_ATTRIBUTE);

  private final RequestMappingHandlerMapping tested;
  private final RequestMappingHandlerMapping stock;
  private final List<String> differences = new ArrayList<>();
  private int requests;
  private int handled;
  private int errors;

  HandlerMappingComparator(RequestMappingHandlerMapping tested, ApplicationContext context) {
    this.tested = tested;
    this.stock = createStock(tested, context);
  }

  static RequestMappingHandlerMapping createStock(RequestMappingHandlerMapping source, ApplicationContext context) {
    RequestMappingHandlerMapping stock = new RequestMappingHandlerMapping();
    stock.setPatternParser(source.getPatternParser());
    stock.setContentNegotiationManager(source.getContentNegotiationManager());
    stock.setApplicationContext(context);
    source.getHandlerMethods().forEach(
        (info, method) -> stock.registerMapping(info, method.getBean(), method.getMethod()));
    return stock;
  }

  void compareAll() {
    Set<String> urls = new LinkedHashSet<>();
    for (RequestMappingInfo info : tested.getHandlerMethods().keySet()) {
      for (PathPattern pattern : info.getPathPatternsCondition().getPatterns()) {
        String url = toUrl(pattern.getPatternString(), "1");
        urls.add(url);
        urls.add(toUrl(pattern.getPatternString(), "some%20name"));
        urls.addAll(mutate(url));
        compareHeaders(info, url);
      }
    }
    for (String url : urls) {
      METHODS.forEach(method -> compare(method, url, Map.of()));
      compare("OPTIONS", url, Map.of("Origin", "http://example.com", "Access-Control-Request-Method", "POST"));
    }
  }

  private void compareHeaders(RequestMappingInfo info, String url) {
    info.getMethodsCondition().getMethods().forEach(method -> {
      for (String contentType : CONTENT_TYPES) {
        for (String accept : ACCEPT_TYPES) {
          Map<String, String> headers = new LinkedHashMap<>();
          if (!contentType.isEmpty()) {
            headers.put("Content-Type", contentType);
            headers.put("Content-Length", "10");
          }
          if (!accept.isEmpty()) {
            headers.put("Accept", accept);
          }
          compare(method.name(), url, headers);
        }
      }
    });
  }

  void compare(String method, String url, Map<String, String> headers) {
    requests++;
    Map<String, Object> expected = describe(stock, method, url, headers);
    Map<String, Object> actual = describe(tested, method, url, headers);
    if (expected.containsKey("handler")) {
      handled++;
    } else if (expected.containsKey("error")) {
      errors++;
    }
    if (!expected.equals(actual)) {
      differences.add(method + ' ' + url + ' ' + headers + "\n  stock:  " + expected + "\n  tested: " + actual);
    }
  }

  private static Map<String, Object> describe(RequestMappingHandlerMapping mapping, String method, String url,
      Map<String, String> headers) {
    MockHttpServletRequest request = createRequest(method, url, headers);
    Map<String, Object> result = new LinkedHashMap<>();
    try {
      HandlerExecutionChain chain = mapping.getHandler(request);
      if (chain != null) {
        result.put("handler", describe(chain.getHandler()));
      }
    } catch (Exception e) {
      result.put("error", describe(e));
    }
    // a preflight request can match several equal mappings, the first one depends on the registration order
    if (!CorsUtils.isPreFlightRequest(request)
        && request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod bestMatch) {
      result.put("bestMatch", bestMatch.getMethod());
    }
    ATTRIBUTES.forEach(name -> result.put(name, String.valueOf(request.getAttribute(name))));
    return result;
  }

  static MockHttpServletRequest createRequest(String method, String url, Map<String, String> headers) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, url);
    headers.forEach(request::addHeader);
    return request;
  }

  private static Object describe(Object handler) throws ReflectiveOperationException {
    if (!(handler instanceof HandlerMethod handlerMethod)) {
      return handler.getClass();
    }
    if (handlerMethod.getMethod().getReturnType() == HttpHeaders.class
        && handlerMethod.getBeanType().getName().startsWith("org.springframework.web.servlet")) {
      // the handler that Spring MVC creates for OPTIONS: compare the response
      handlerMethod.getMethod().setAccessible(true);
      HttpHeaders headers = (HttpHeaders) handlerMethod.getMethod().invoke(handlerMethod.getBean());
      return headers.getAllow().stream().map(Object::toString).collect(Collectors.toCollection(TreeSet::new));
    }
    return handlerMethod.getMethod();
  }

  private static Object describe(Exception exception) {
    Set<String> details = new TreeSet<>();
    if (exception instanceof HttpRequestMethodNotSupportedException e && e.getSupportedMethods() != null) {
      details.addAll(List.of(e.getSupportedMethods()));
    } else if (exception instanceof HttpMediaTypeException e) {
      e.getSupportedMediaTypes().forEach(type -> details.add(type.toString()));
    } else {
      // sorted parts: the order of ambiguous methods in the message depends on the registration order
      details.addAll(List.of(String.valueOf(exception.getMessage()).split("[{}]|, ")));
    }
    return exception.getClass().getName() + details;
  }

  private static String toUrl(String pattern, String value) {
    return pattern.replaceAll("\\{\\*[^/]*}", "a/b")
        .replaceAll("\\{[^/]*}", value)
        .replace("**", "a/b")
        .replace("*", "a");
  }

  /**
   * Unusual variants of a URL. Replacing one segment with a literal known to other mappings leads to several matches.
   */
  private Collection<String> mutate(String url) {
    List<String> result = new ArrayList<>(List.of(url + '/', url + "/extra", url + ";a=1", url + ".json", '/' + url,
        url.toUpperCase(), url.replaceFirst("/([a-z])([^/]*)$", "//$1$2")));
    int last = url.lastIndexOf('/');
    if (last > 0) {
      result.add(url.substring(0, last));
      String name = url.substring(last + 1);
      if (!name.isEmpty()) {
        result.add(url.substring(0, last + 1) + '%' + Integer.toHexString(name.charAt(0)) + name.substring(1));
      }
      for (String literal : List.of("latest", "names", "all", "item", "launch", "bulk", "history", "")) {
        result.add(url.substring(0, last + 1) + literal);
      }
    }
    return result;
  }

  List<String> differences() {
    return differences;
  }

  int requests() {
    return requests;
  }

  int handled() {
    return handled;
  }

  int errors() {
    return errors;
  }
}
