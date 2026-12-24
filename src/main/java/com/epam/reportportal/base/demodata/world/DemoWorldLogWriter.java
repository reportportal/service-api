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

import com.epam.reportportal.base.demodata.world.model.DemoLogEntry;
import com.epam.reportportal.base.infrastructure.persistence.binary.AttachmentBinaryDataService;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.AttachmentMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LogLevel;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.stereotype.Service;

/**
 * Writes the logs of demo items and their attached files.
 *
 * <ul>
 *   <li>Logs are saved through {@link LogRepository#saveAll(Iterable)} in batches of {@value #BATCH_SIZE}, with
 *   {@code logTime = T0 + offsetMs}; {@code ${case:KEY}} placeholders in messages are replaced.</li>
 *   <li>Attached files are read from the world ({@code attachments/<sha>-<name>}, stored under {@code <name>}) and
 *   saved through {@link AttachmentBinaryDataService#saveFileAndAttachToLog}, which handles both bucket modes. Their
 *   creation date is the generation moment, not the backdated log time: the screenshot retention (14 days by default)
 *   would otherwise purge the files of the oldest launches right away.</li>
 * </ul>
 * Logs are not indexed for the analyzer here; indexing runs explicitly after the defect decisions.
 */
@Service
public class DemoWorldLogWriter {

  /**
   * Logs saved per {@code saveAll} call.
   */
  public static final int BATCH_SIZE = 500;

  private final LogRepository logRepository;
  private final AttachmentBinaryDataService attachmentBinaryDataService;
  private final DemoWorldReader reader;
  private final Clock clock;

  /**
   * @param logRepository               saves the logs
   * @param attachmentBinaryDataService stores the files and attaches them to their logs
   * @param reader                      the world the attached files are read from
   */
  @Autowired
  public DemoWorldLogWriter(LogRepository logRepository, AttachmentBinaryDataService attachmentBinaryDataService,
      DemoWorldReader reader) {
    this(logRepository, attachmentBinaryDataService, reader, Clock.systemUTC());
  }

  DemoWorldLogWriter(LogRepository logRepository, AttachmentBinaryDataService attachmentBinaryDataService,
      DemoWorldReader reader, Clock clock) {
    this.logRepository = logRepository;
    this.attachmentBinaryDataService = attachmentBinaryDataService;
    this.reader = reader;
    this.clock = clock;
  }

  /**
   * Starts collecting the logs of one launch. Call {@link Batch#flush()} once all items are added.
   *
   * @param launch    the launch the items belong to
   * @param demoClock T0 of this generation
   * @param caseIds   case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @return a batch
   */
  public Batch batch(Launch launch, DemoClock demoClock, Function<String, String> caseIds) {
    return new Batch(launch, demoClock, caseIds);
  }

  /**
   * The logs of one launch waiting to be saved.
   */
  public final class Batch {

    private final Launch launch;
    private final DemoClock demoClock;
    private final Function<String, String> caseIds;
    private final List<Log> logs = new ArrayList<>();
    private final List<String> attachments = new ArrayList<>();

    private Batch(Launch launch, DemoClock demoClock, Function<String, String> caseIds) {
      this.launch = launch;
      this.demoClock = demoClock;
      this.caseIds = caseIds;
    }

    /**
     * Adds the logs of an item; saves the batch when it is full.
     *
     * @param item    the item, already saved
     * @param entries its logs in export order
     */
    public void add(TestItem item, List<DemoLogEntry> entries) {
      for (DemoLogEntry entry : entries) {
        Log log = new Log();
        log.setUuid(UUID.randomUUID().toString());
        log.setTestItem(item);
        log.setProjectId(launch.getProjectId());
        log.setLogTime(demoClock.at(entry.offsetMs()));
        log.setLogLevel(LogLevel.toLevel(entry.level()).orElseThrow(
            () -> new IllegalArgumentException("Unknown log level " + entry.level())).toInt());
        log.setLogMessage(DemoCasePlaceholders.replace(entry.message(), caseIds));
        logs.add(log);
        attachments.add(entry.attachment());
        if (logs.size() >= BATCH_SIZE) {
          flush();
        }
      }
    }

    /**
     * Saves the collected logs, then stores and attaches their files.
     */
    public void flush() {
      if (logs.isEmpty()) {
        return;
      }
      logRepository.saveAll(logs);
      for (int i = 0; i < logs.size(); i++) {
        if (attachments.get(i) != null) {
          attach(logs.get(i), attachments.get(i));
        }
      }
      logs.clear();
      attachments.clear();
    }

    private void attach(Log log, String path) {
      String name = fileName(path);
      byte[] data;
      try (InputStream in = reader.resource(path).getInputStream()) {
        data = in.readAllBytes();
      } catch (IOException e) {
        throw new ReportPortalException(ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR,
            "Unable to read demo attachment " + path);
      }
      String contentType = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM).toString();
      attachmentBinaryDataService.saveFileAndAttachToLog(new MockMultipartFile(name, name, contentType, data),
          AttachmentMetaInfo.builder()
              .withProjectId(launch.getProjectId())
              .withLaunchId(launch.getId())
              .withItemId(log.getTestItem().getItemId())
              .withLogId(log.getId())
              .withLaunchUuid(launch.getUuid())
              .withLogUuid(log.getUuid())
              .withFileName(name)
              .withCreationDate(clock.instant())
              .build());
    }
  }

  /**
   * @param path {@code attachments/<sha256-16>-<name>}
   * @return {@code <name>}
   */
  static String fileName(String path) {
    String file = path.substring(path.lastIndexOf('/') + 1);
    int dash = file.indexOf('-');
    return dash < 0 ? file : file.substring(dash + 1);
  }
}
