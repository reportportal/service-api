/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

/**
 * Used for detecting what type of SQL clause should we use.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public enum ConditionType {
  WHERE,
  HAVING,
  /**
   * Conditions of the WHERE clause that replace HAVING conditions, see {@link ToManyCriteria}. They are kept apart from
   * the other WHERE conditions, because the parts of a filter are combined separately and then joined by AND.
   */
  SEMI_JOIN
}
