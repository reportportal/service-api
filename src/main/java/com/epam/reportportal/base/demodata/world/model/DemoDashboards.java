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

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/**
 * {@code packs/<pack>/dashboards.json}: filters and dashboards with their widgets. Widgets refer to filters by name.
 *
 * @param filters    filters
 * @param dashboards dashboards
 */
public record DemoDashboards(List<Filter> filters, List<Dashboard> dashboards) {

  /**
   * A launch filter.
   *
   * @param name        filter name, the reference used by widgets
   * @param description markdown description
   * @param conditions  conditions
   * @param orders      sort orders
   */
  public record Filter(String name, String description, List<Condition> conditions, List<Order> orders) {

  }

  /**
   * A filter condition.
   *
   * @param filteringField field
   * @param condition      condition
   * @param value          value
   */
  public record Condition(String filteringField, String condition, String value) {

  }

  /**
   * A filter sort order.
   *
   * @param sortingColumn column
   * @param isAsc         {@code true} for ascending
   */
  public record Order(String sortingColumn, @JsonProperty("isAsc") boolean isAsc) {

  }

  /**
   * A dashboard.
   *
   * @param name        dashboard name
   * @param description description
   * @param widgets     widgets
   */
  public record Dashboard(String name, String description, List<Widget> widgets) {

  }

  /**
   * A widget, with its layout on the dashboard.
   *
   * @param name        widget name
   * @param type        widget type
   * @param description description
   * @param filters     names of the filters it uses
   * @param fields      content fields
   * @param itemsCount  items count
   * @param allowEmpty  whether an empty widget is allowed
   * @param options     widget options as exported
   * @param layout      position and size
   */
  public record Widget(String name, String type, String description, List<String> filters, List<String> fields,
                       Integer itemsCount, boolean allowEmpty, Map<String, Object> options, Layout layout) {

  }

  /**
   * Widget position and size.
   *
   * @param x column
   * @param y row
   * @param w width
   * @param h height
   */
  public record Layout(int x, int y, int w, int h) {

  }
}
