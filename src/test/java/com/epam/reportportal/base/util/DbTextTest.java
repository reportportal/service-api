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

package com.epam.reportportal.base.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DbTextTest {

  @Test
  void nulCharactersAreReplaced() {
    assertEquals("a\uFFFDb", DbText.clean("a\0b"));
    assertEquals("\uFFFD\uFFFDa\uFFFD", DbText.clean("\0\0a\0"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " text ", "\u0001\u001B[31mred\u001B[0m\r\n\t\u007F", "a\uD800b", "\uFFFD\uFFFF",
      "\u0416\u0443\u043A \uD83D\uDC1E"})
  void otherTextsAreReturnedAsTheSameObject(String text) {
    assertSame(text, DbText.clean(text));
  }

  @Test
  void nullIsKept() {
    assertNull(DbText.clean(null));
  }
}
