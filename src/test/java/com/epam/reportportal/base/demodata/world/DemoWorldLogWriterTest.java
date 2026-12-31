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

package com.epam.reportportal.base.demodata.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.epam.reportportal.base.demodata.world.model.DemoLogEntry;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

class DemoWorldLogWriterTest {

  private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");

  private final LogRepository logRepository = mock(LogRepository.class);
  private final AttachmentBinaryDataService attachments = mock(AttachmentBinaryDataService.class);
  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
  private final DemoWorldLogWriter writer =
      new DemoWorldLogWriter(logRepository, attachments, reader, Clock.fixed(NOW, ZoneOffset.UTC));
  private final DemoClock clock = new DemoClock(Instant.parse("2026-12-24T08:00:00Z"), 2700, 15);

  private static Launch launch() {
    Launch launch = new Launch();
    launch.setId(7L);
    launch.setProjectId(3L);
    launch.setUuid(DemoUuids.demoUuid("p", "l", "b"));
    return launch;
  }

  @Test
  void savesInBatches() {
    DemoWorldLogWriter.Batch batch = writer.batch(launch(), clock, UnaryOperator.identity());
    List<DemoLogEntry> entries = IntStream.range(0, DemoWorldLogWriter.BATCH_SIZE + 1)
        .mapToObj(i -> new DemoLogEntry("info", -i, "m" + i, null)).toList();
    batch.add(new TestItem(), entries);
    verify(logRepository, times(1)).saveAll(any());
    batch.flush();
    verify(logRepository, times(2)).saveAll(any());
    batch.flush();
    verify(logRepository, times(2)).saveAll(any());
    verifyNoInteractions(attachments);
  }

  @Test
  void attachesFilesWithTheGenerationMomentAsCreationDate() {
    String path = reader.manifest().files().keySet().stream().filter(f -> f.startsWith("attachments/"))
        .findFirst().orElseThrow();
    TestItem item = new TestItem();
    item.setItemId(11L);
    DemoWorldLogWriter.Batch batch = writer.batch(launch(), clock, k -> "TC1");
    batch.add(item, List.of(new DemoLogEntry("error", -1000, "see ${case:RP-1}", path)));
    batch.flush();
    ArgumentCaptor<MultipartFile> file = ArgumentCaptor.forClass(MultipartFile.class);
    ArgumentCaptor<AttachmentMetaInfo> meta = ArgumentCaptor.forClass(AttachmentMetaInfo.class);
    verify(attachments).saveFileAndAttachToLog(file.capture(), meta.capture());
    String name = DemoWorldLogWriter.fileName(path);
    assertThat(name).doesNotContain("/").isEqualTo(path.substring("attachments/".length() + 17));
    assertThat(file.getValue().getOriginalFilename()).isEqualTo(name);
    assertThat(file.getValue().getSize()).isPositive();
    assertThat(meta.getValue().getCreationDate()).isEqualTo(NOW);
    assertThat(meta.getValue().getFileName()).isEqualTo(name);
    assertThat(meta.getValue().getLaunchId()).isEqualTo(7L);
    assertThat(meta.getValue().getItemId()).isEqualTo(11L);
    assertThat(meta.getValue().getProjectId()).isEqualTo(3L);
  }
}
