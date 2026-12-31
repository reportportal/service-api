/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.core.item.identity;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.Parameter;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import java.util.Collection;
import java.util.List;

/**
 * Unique id generator for designate test item's originality
 *
 * @author Pavel_Bortnik
 * @since V3.2
 */
public interface UniqueIdGenerator {

  /**
   * Generates the unique identifier for test item
   *
   * @param testItem  source for id
   * @param launch    {@link Launch}
   * @param parentIds all {@link TestItem} ancestors' ids
   * @return unique id
   */
  String generate(TestItem testItem, List<Long> parentIds, Launch launch);

  /**
   * Generates unique id from already resolved values without loading test item entities. The result equals
   * {@link #generate(TestItem, List, Launch)} for the same item.
   *
   * @param projectId  {@link Launch#getProjectId()}
   * @param launchName {@link Launch#getName()}
   * @param pathNames  names of all parent items ordered by their ids, as they are stored (empty names included)
   * @param itemName   {@link TestItem#getName()}
   * @param parameters {@link TestItem#getParameters()}
   * @return unique id
   */
  String generate(Long projectId, String launchName, List<String> pathNames, String itemName,
      Collection<Parameter> parameters);

  /**
   * Validate if string has been generated automatically
   *
   * @param encoded encoded
   * @return true if it has been generated automatically
   */
  boolean validate(String encoded);

}
