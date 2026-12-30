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


package com.epam.reportportal.base.infrastructure.commons;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class TikaContentTypeResolverTest {

  private final TikaContentTypeResolver resolver = new TikaContentTypeResolver();

  @Test
  void sharedDetectorWorksForParallelCalls() throws IOException {
    var files = Map.of(
        "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0},
        "text/plain", "plain text".getBytes(StandardCharsets.UTF_8),
        "application/zip", zip(),
        "application/pdf", "%PDF-1.7\n".getBytes(StandardCharsets.UTF_8));

    IntStream.range(0, 200).parallel().forEach(i -> files.forEach((type, content) ->
        assertThat(resolver.detectContentType(new ByteArrayInputStream(content)))
            .isEqualTo(type)));
  }

  private byte[] zip() throws IOException {
    var bytes = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("a.txt"));
      zip.write(1);
      zip.closeEntry();
    }
    return bytes.toByteArray();
  }
}
