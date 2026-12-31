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

package com.epam.reportportal.base.core.item.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.item.identity.IdentityUtil;
import com.epam.reportportal.base.core.item.identity.TestItemUniqueIdGenerator;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.Parameter;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.google.common.collect.Sets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class TestItemUniqueIdGeneratorTest {

  @Mock
  private TestItemRepository testItemRepository;

  @InjectMocks
  private TestItemUniqueIdGenerator uniqueIdGenerator;

  @Test
  void validateTest() {
    assertFalse(uniqueIdGenerator.validate(""));
    assertFalse(uniqueIdGenerator.validate(null));
    assertFalse(uniqueIdGenerator.validate("qwerty"));
    assertTrue(uniqueIdGenerator.validate("auto: 123456789"));
  }

  /**
   * The unique id from names must equal the unique id from loaded parents, for names that are empty or missing too.
   */
  @Test
  void uniqueIdFromNamesEqualsUniqueIdFromLoadedParents() {
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setProjectId(7L);
    launch.setName("launchName");
    TestItem testItem = new TestItem();
    testItem.setItemId(5L);
    testItem.setName("itemName");
    testItem.setPath("1.2.3.4.5");
    Parameter withKey = new Parameter();
    withKey.setKey("key");
    withKey.setValue("value");
    Parameter withoutKey = new Parameter();
    withoutKey.setValue("only value");
    testItem.setParameters(new LinkedHashSet<>(List.of(withKey, withoutKey)));
    final List<Long> parentIds = IdentityUtil.getParentIds(testItem);
    // returned in another order than the ids: the generator sorts by id
    List<String> namesById = Arrays.asList("suite", "", null, "step");
    List<TestItem> parents = new ArrayList<>();
    for (long id : new long[]{4L, 2L, 1L, 3L}) {
      TestItem parent = new TestItem();
      parent.setItemId(id);
      parent.setName(namesById.get((int) id - 1));
      parents.add(parent);
    }
    when(testItemRepository.findAllById(parentIds)).thenReturn(parents);

    String fromParents = uniqueIdGenerator.generate(testItem, parentIds, launch);
    String fromNames = uniqueIdGenerator.generate(7L, "launchName", namesById, "itemName",
        testItem.getParameters());

    assertEquals(fromParents, fromNames);
  }

  @Test
  void generateTest() {
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setProjectId(1L);
    launch.setName("launchName");

    TestItem testItem = new TestItem();
    testItem.setItemId(3L);
    testItem.setName("itemName");
    testItem.setPath("1.2.3");

    HashMap<Long, String> pathNamesMap = new HashMap<>();
    pathNamesMap.put(1L, "first");
    pathNamesMap.put(2L, "second");
    pathNamesMap.put(3L, "third");

    Parameter param1 = new Parameter();
    param1.setKey("key1");
    param1.setValue("val1");
    Parameter param2 = new Parameter();
    param1.setKey("key2");
    param1.setValue("val2");
    testItem.setParameters(Sets.newHashSet(param1, param2));
    testItem.setLaunchId(1L);

    Map<Long, String> pathNames = new LinkedHashMap<>();
    pathNames.put(1L, "suite");
    pathNames.put(2L, "test");

    List<TestItem> parents = pathNames.entrySet().stream().map(entry -> {
      TestItem parent = new TestItem();
      parent.setItemId(entry.getKey());
      parent.setName(entry.getValue());
      return parent;
    }).collect(Collectors.toList());

    final List<Long> parentIds = IdentityUtil.getParentIds(testItem);

    when(testItemRepository.findAllById(parentIds)).thenReturn(parents);
    String generated = uniqueIdGenerator.generate(testItem, parentIds, launch);

    assertNotNull(generated);
    assertTrue(generated.startsWith("auto:"));
  }
}
