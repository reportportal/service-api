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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.PathContainer.Element;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.http.server.PathContainer.Separator;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.condition.PathPatternsRequestCondition;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.util.pattern.PathPattern;

/**
 * Immutable index of request mappings: a tree of path segments per HTTP method. For a request it returns the mappings
 * that can match by HTTP method and path. The result may contain mappings that do not match (it never checks the other
 * conditions), but it never misses one that does.
 *
 * <p>Only patterns built from plain literals and simple <code>{name}</code> variables are put into the tree. A mapping
 * with any other pattern (wildcards, regular expressions, trailing slash, empty path) is returned for every path.
 */
final class RequestMappingIndex {

  /**
   * Methods with plain matching rules. OPTIONS (also CORS preflight) and HEAD have special handling in Spring MVC.
   */
  private static final List<RequestMethod> INDEXED_METHODS = List.of(RequestMethod.GET, RequestMethod.POST,
      RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

  private static final Pattern LITERAL = Pattern.compile("[^{}*?\\\\]+");
  private static final Pattern VARIABLE = Pattern.compile("\\{[^{}*?\\\\:]+}");

  private final Map<String, MethodIndex> methods = new HashMap<>();

  RequestMappingIndex(Collection<RequestMappingInfo> mappings) {
    INDEXED_METHODS.forEach(method -> methods.put(method.name(), new MethodIndex()));
    for (RequestMappingInfo mapping : mappings) {
      List<List<String>> paths = parsePatterns(mapping.getPathPatternsCondition());
      Set<RequestMethod> declared = mapping.getMethodsCondition().getMethods();
      for (RequestMethod method : INDEXED_METHODS) {
        if (declared.isEmpty() || declared.contains(method)) {
          methods.get(method.name()).add(mapping, paths);
        }
      }
    }
  }

  /**
   * Finds the mappings that can match a request.
   *
   * @param method HTTP method of the request
   * @param path   parsed path within the application
   * @return mappings without duplicates, or {@code null} if the index does not cover such a request
   */
  List<RequestMappingInfo> findCandidates(String method, PathContainer path) {
    MethodIndex index = methods.get(method);
    if (index == null) {
      return null;
    }
    List<String> segments = parseSegments(path);
    if (segments == null) {
      return null;
    }
    List<RequestMappingInfo> result = new ArrayList<>(index.notIndexed);
    index.root.collect(segments, 0, result);
    return result;
  }

  /**
   * Returns the decoded segments of a path like {@code /a/b}, or {@code null} if the path looks different: is empty,
   * has a trailing or a double slash, or a segment without a value.
   */
  private static List<String> parseSegments(PathContainer path) {
    List<Element> elements = path.elements();
    int size = elements.size();
    if (size == 0 || size % 2 != 0) {
      return null;
    }
    List<String> segments = new ArrayList<>(size / 2);
    for (int i = 0; i < size; i += 2) {
      if (!(elements.get(i) instanceof Separator)
          || !(elements.get(i + 1) instanceof PathSegment segment)
          || segment.valueToMatch().isEmpty()) {
        return null;
      }
      segments.add(segment.valueToMatch());
    }
    return segments;
  }

  /**
   * Splits all patterns of a mapping into segments; a variable segment is {@code null}. Returns {@code null} if at
   * least one of the patterns cannot be indexed.
   */
  private static List<List<String>> parsePatterns(PathPatternsRequestCondition condition) {
    if (condition == null || condition.isEmptyPathMapping()) {
      return null;
    }
    List<List<String>> result = new ArrayList<>();
    for (PathPattern pattern : condition.getPatterns()) {
      String value = pattern.getPatternString();
      if (!value.startsWith("/")) {
        return null;
      }
      List<String> segments = new ArrayList<>();
      for (String segment : value.substring(1).split("/", -1)) {
        if (LITERAL.matcher(segment).matches()) {
          segments.add(segment);
        } else if (VARIABLE.matcher(segment).matches()) {
          segments.add(null);
        } else {
          return null;
        }
      }
      result.add(segments);
    }
    return result;
  }

  private static final class MethodIndex {

    private final Node root = new Node();
    private final List<RequestMappingInfo> notIndexed = new ArrayList<>();

    private void add(RequestMappingInfo mapping, List<List<String>> paths) {
      if (paths == null) {
        notIndexed.add(mapping);
      } else {
        paths.forEach(path -> root.add(mapping, path));
      }
    }
  }

  private static final class Node {

    private final Map<String, Node> literals = new HashMap<>();
    private final List<RequestMappingInfo> mappings = new ArrayList<>(1);
    private Node variable;

    private void add(RequestMappingInfo mapping, List<String> path) {
      Node node = this;
      for (String segment : path) {
        if (segment != null) {
          node = node.literals.computeIfAbsent(segment, key -> new Node());
        } else {
          if (node.variable == null) {
            node.variable = new Node();
          }
          node = node.variable;
        }
      }
      node.mappings.add(mapping);
    }

    private void collect(List<String> segments, int depth, List<RequestMappingInfo> result) {
      if (depth == segments.size()) {
        for (RequestMappingInfo mapping : mappings) {
          // two patterns of one mapping can match the same path
          if (!result.contains(mapping)) {
            result.add(mapping);
          }
        }
        return;
      }
      Node literal = literals.get(segments.get(depth));
      if (literal != null) {
        literal.collect(segments, depth + 1, result);
      }
      if (variable != null) {
        variable.collect(segments, depth + 1, result);
      }
    }
  }
}
