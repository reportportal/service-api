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
 * {@code manifest.json}: the index of an export.
 *
 * @param format             format id, e.g. {@code rp-demo-export/2}
 * @param packs              the packs of this export
 * @param counts             counts the export claims
 * @param bytes              total size of the listed files
 * @param files              every file except the manifest, with its sha256
 * @param offlineT0ForChecks T0 (epoch seconds) the kit's own checks use; not used for generation
 * @param t0                 note on T0
 */
public record DemoManifest(String format, List<String> packs, Counts counts, long bytes,
                           Map<String, String> files, Double offlineT0ForChecks, String t0) {

  /**
   * Counts of the export.
   *
   * @param people           people in {@code org.json}
   * @param projects         projects in {@code org.json}
   * @param tickets          tickets in {@code tickets.json}
   * @param attachmentFiles  files under {@code attachments/}
   * @param attachmentBytes  their total size
   * @param packs            pack name to its counts ({@code launches}, {@code items}, {@code nested steps}, ...)
   */
  public record Counts(Integer people, Integer projects, Integer tickets,
                       @JsonProperty("attachment files") Integer attachmentFiles,
                       @JsonProperty("attachment bytes") Long attachmentBytes,
                       Map<String, Map<String, Long>> packs) {

  }
}
