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

package com.epam.reportportal.base.ws.converter.converters;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.infrastructure.persistence.entity.ItemAttribute;
import com.epam.reportportal.base.reporting.AttributeResource;
import org.junit.jupiter.api.Test;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
class AttributeConverterTest {

  @Test
  void fromResource() {
    AttributeResource resource = new AttributeResource("key", "val");
    final ItemAttribute itemAttribute = AttributeConverter.FROM_RESOURCE.apply(resource);

    assertEquals(itemAttribute.getKey(), resource.getKey());
    assertEquals(itemAttribute.getValue(), resource.getValue());
    assertEquals(itemAttribute.isSystem(), false);
  }

  @Test
  void nulCharactersAreReplaced() {
    AttributeResource resource = new AttributeResource("k\0", "v\0");

    assertEquals("k\uFFFD", AttributeConverter.FROM_RESOURCE.apply(resource).getKey());
    assertEquals("v\uFFFD", AttributeConverter.FROM_RESOURCE.apply(resource).getValue());
    assertEquals("k\uFFFD", AttributeConverter.FROM_LAUNCH_RESOURCE.apply(resource).getKey());
    assertEquals("v\uFFFD", AttributeConverter.FROM_LAUNCH_RESOURCE.apply(resource).getValue());
  }
}
