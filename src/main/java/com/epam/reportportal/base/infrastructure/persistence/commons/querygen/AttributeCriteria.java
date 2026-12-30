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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ItemAttributeConstant.KEY_VALUE_SEPARATOR;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.ITEM_ATTRIBUTE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH_ATTRIBUTE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM;

import java.util.ArrayList;
import java.util.List;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * Attributes of launches and items as {@link ToManyCriteria}.
 *
 * <p>A composite criteria sees an attribute as three strings: {@code key:}, {@code value} and {@code key:value}. The
 * strings are not built in the query, the given one is taken apart instead: this lets the database use the index by key
 * and value. A key may contain the separator, so each position of the separator is a possible end of the key.
 */
final class AttributeCriteria {

  private static final Condition LAUNCH_LINK = LAUNCH_ATTRIBUTE.LAUNCH_ID.eq(LAUNCH.ID);
  private static final Condition ITEM_LINK = ITEM_ATTRIBUTE.ITEM_ID.eq(TEST_ITEM.ITEM_ID);
  private static final Condition LAUNCH_NOT_SYSTEM = LAUNCH_LINK.and(LAUNCH_ATTRIBUTE.SYSTEM.eq(false));
  private static final Condition ITEM_NOT_SYSTEM = ITEM_LINK.and(ITEM_ATTRIBUTE.SYSTEM.eq(false));
  private static final Condition LAUNCH_HAS_NOT_SYSTEM = exists(LAUNCH_ATTRIBUTE, LAUNCH_NOT_SYSTEM);
  private static final Condition ITEM_HAS_NOT_SYSTEM = exists(ITEM_ATTRIBUTE, ITEM_NOT_SYSTEM);

  private AttributeCriteria() {
    //static only
  }

  static ToManyCriteria launchField(Field<String> field) {
    return ToManyCriteria.builder(LAUNCH_ATTRIBUTE, LAUNCH_LINK, field)
        .withRows(LAUNCH_ATTRIBUTE, LAUNCH_NOT_SYSTEM, value -> field.eq((String) value))
        .withArrayPresence(LAUNCH_HAS_NOT_SYSTEM)
        .build();
  }

  static ToManyCriteria launchComposite() {
    return ToManyCriteria.builder(LAUNCH_ATTRIBUTE, LAUNCH_LINK, LAUNCH_ATTRIBUTE.KEY)
        .withRows(LAUNCH_ATTRIBUTE, LAUNCH_NOT_SYSTEM,
            value -> isComposite(LAUNCH_ATTRIBUTE.KEY, LAUNCH_ATTRIBUTE.VALUE, (String) value))
        .withArrayPresence(LAUNCH_HAS_NOT_SYSTEM)
        .build();
  }

  /**
   * Key or value of the item attributes. The aggregated array of an item without attributes is not {@code null}: the
   * empty row of the outer join has no system flag, so it passes the filter of the array.
   */
  static ToManyCriteria itemField(Field<String> field) {
    Condition notSystem = ITEM_LINK.and(DSL.coalesce(ITEM_ATTRIBUTE.SYSTEM, false).eq(false));
    return ToManyCriteria.builder(ITEM_ATTRIBUTE, ITEM_LINK, field)
        .withRows(ITEM_ATTRIBUTE, notSystem, value -> field.eq((String) value))
        .withArrayPresence(exists(ITEM_ATTRIBUTE, notSystem).or(DSL.not(exists(ITEM_ATTRIBUTE, ITEM_LINK))))
        .build();
  }

  /**
   * Attributes of the item and of its launch as {@code key:value}.
   */
  static ToManyCriteria itemLevel() {
    return ToManyCriteria.builder(ITEM_ATTRIBUTE, ITEM_LINK, ITEM_ATTRIBUTE.KEY)
        .withRows(ITEM_ATTRIBUTE, ITEM_NOT_SYSTEM,
            value -> isKeyWithValue(ITEM_ATTRIBUTE.KEY, ITEM_ATTRIBUTE.VALUE, (String) value))
        .withRows(LAUNCH_ATTRIBUTE, LAUNCH_NOT_SYSTEM,
            value -> isKeyWithValue(LAUNCH_ATTRIBUTE.KEY, LAUNCH_ATTRIBUTE.VALUE, (String) value))
        .withArrayPresence(ITEM_HAS_NOT_SYSTEM.or(LAUNCH_HAS_NOT_SYSTEM))
        .build();
  }

  static ToManyCriteria itemComposite() {
    return ToManyCriteria.builder(ITEM_ATTRIBUTE, ITEM_LINK, ITEM_ATTRIBUTE.KEY)
        .withRows(ITEM_ATTRIBUTE, ITEM_NOT_SYSTEM,
            value -> isComposite(ITEM_ATTRIBUTE.KEY, ITEM_ATTRIBUTE.VALUE, (String) value))
        .withRows(LAUNCH_ATTRIBUTE, LAUNCH_NOT_SYSTEM,
            value -> isComposite(LAUNCH_ATTRIBUTE.KEY, LAUNCH_ATTRIBUTE.VALUE, (String) value))
        .withArrayPresence(ITEM_HAS_NOT_SYSTEM.or(LAUNCH_HAS_NOT_SYSTEM))
        .build();
  }

  /**
   * All attributes of the item and the system attributes of its launch. The aggregated array has the strings {@code ""}
   * and {@code ":"} for an item or a launch without attributes, so the rows can not answer for these two values.
   */
  static ToManyCriteria itemCompositeSystem() {
    return ToManyCriteria.builder(ITEM_ATTRIBUTE, ITEM_LINK, ITEM_ATTRIBUTE.KEY)
        .withRows(ITEM_ATTRIBUTE, ITEM_LINK,
            value -> isComposite(ITEM_ATTRIBUTE.KEY, ITEM_ATTRIBUTE.VALUE, (String) value))
        .withRows(LAUNCH_ATTRIBUTE, LAUNCH_LINK.and(DSL.coalesce(LAUNCH_ATTRIBUTE.SYSTEM, true).eq(true)),
            value -> isComposite(LAUNCH_ATTRIBUTE.KEY, LAUNCH_ATTRIBUTE.VALUE, (String) value))
        .withSupportedValues(value -> !"".equals(value) && !KEY_VALUE_SEPARATOR.equals(value))
        .build();
  }

  private static Condition exists(Table<? extends Record> table, Condition condition) {
    return DSL.exists(DSL.selectOne().from(table).where(condition));
  }

  private static Condition isComposite(Field<String> key, Field<String> value, String composite) {
    List<Condition> variants = new ArrayList<>();
    variants.add(value.eq(composite));
    if (composite.endsWith(KEY_VALUE_SEPARATOR)) {
      variants.add(key.eq(composite.substring(0, composite.length() - KEY_VALUE_SEPARATOR.length())));
    }
    variants.add(isKeyWithValue(key, value, composite));
    return DSL.or(variants);
  }

  private static Condition isKeyWithValue(Field<String> key, Field<String> value, String keyWithValue) {
    List<Condition> variants = new ArrayList<>();
    for (int end = keyWithValue.indexOf(KEY_VALUE_SEPARATOR); end >= 0;
        end = keyWithValue.indexOf(KEY_VALUE_SEPARATOR, end + 1)) {
      Condition sameKey = end == 0 ? key.eq("").or(key.isNull()) : key.eq(keyWithValue.substring(0, end));
      variants.add(sameKey.and(value.eq(keyWithValue.substring(end + KEY_VALUE_SEPARATOR.length()))));
    }
    return variants.isEmpty() ? DSL.falseCondition() : DSL.or(variants);
  }
}
