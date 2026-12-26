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

import static com.epam.reportportal.base.demodata.world.DemoWorldGenerator.HERO_PACK;
import static com.epam.reportportal.base.demodata.world.DemoWorldGenerator.START_PACK;

import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The demo data a project can have: the start pack (Quick sample) or the hero pack (Full demo), one at a time. Both are
 * written by a job; the start pack by anybody who may edit the project, the hero pack, which changes much more of the
 * project's settings, only by an administrator or an organization manager.
 */
@Service
@RequiredArgsConstructor
public class DemoProjectPacks {

  /**
   * The packs a project can have, in the order they are offered.
   */
  public static final List<String> PROJECT_PACKS = List.of(START_PACK, HERO_PACK);

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoProjectPacks.class);
  private static final Map<String, String> LABELS = Map.of(START_PACK, "Quick sample", HERO_PACK, "Full demo");

  private final DemoWorldReader reader;
  private final DemoWorldGenerator generator;
  private final DemoWorldDeleteService deleteService;
  private final DemoWorldJobs jobs;

  /**
   * @param membership     the project
   * @param mayWriteHero   {@code true} when the caller may write the hero pack
   * @return the pack in the project, its running job and what the caller may do
   */
  public DemoProjectStatus status(MembershipDetails membership, boolean mayWriteHero) {
    List<DemoProjectStatus.Pack> packs = PROJECT_PACKS.stream().filter(reader.packs()::contains)
        .map(name -> new DemoProjectStatus.Pack(name, !HERO_PACK.equals(name) || mayWriteHero)).toList();
    return new DemoProjectStatus(writtenPack(membership).orElse(null),
        jobs.active(membership.getProjectId()).orElse(null), packs);
  }

  /**
   * @param membership the project
   * @return the project pack written in the project; the hero pack is checked first, it holds the start pack's
   *     library
   */
  public Optional<String> writtenPack(MembershipDetails membership) {
    return PROJECT_PACKS.reversed().stream().filter(reader.packs()::contains)
        .filter(name -> deleteService.isWritten(reader.pack(name), membership)).findFirst();
  }

  /**
   * Checks the request and queues the job that writes the pack; with {@code replace} the job first deletes the other
   * pack. When the new pack then fails, its own data is removed again and the deleted pack stays deleted.
   *
   * @param packName     the pack
   * @param replace      {@code true} to replace the other pack when it is in the project
   * @param mayWriteHero {@code true} when the caller may write the hero pack
   * @param user         the user the data is made by
   * @param membership   the project, with the membership the writers need
   * @return the queued job
   * @throws ReportPortalException 400 for a pack that a project cannot have, 403 for the hero pack without the role,
   *                               409 when this pack is there, when the other one is there and {@code replace} is
   *                               not set, when a job of the project runs, or when the pack's defect types do not fit
   */
  public DemoJobStatus submit(String packName, boolean replace, boolean mayWriteHero, ReportPortalUser user,
      MembershipDetails membership) {
    checkPack(packName, mayWriteHero);
    checkWritable(packName, replace, membership);
    generator.check(packName, user, membership);
    return jobs.submit(packName + "-pack", membership, progress -> {
      Optional<String> written = checkWritable(packName, replace, membership);
      Map<String, Long> counts = new LinkedHashMap<>();
      if (written.isPresent()) {
        progress.step("delete");
        DeleteResult removed = generator.delete(written.get(), user, membership);
        LOGGER.info("Demo pack '{}' replaced by '{}' in project '{}': removed {} launches", written.get(), packName,
            membership.getProjectKey(), removed.launches());
        counts.put("replacedLaunches", (long) removed.launches());
      }
      counts.putAll(DemoWorldJobs.counts(generator.generate(packName, true, user, membership, progress)));
      return counts;
    });
  }

  /**
   * Deletes the pack written in the project.
   *
   * @param mayWriteHero {@code true} when the caller may write the hero pack
   * @param user         the user the deletion is made by
   * @param membership   the project
   * @return what was deleted and kept; zeros when no pack is in the project
   * @throws ReportPortalException 403 for the hero pack without the role, 409 while a job of the project runs
   */
  public DeleteResult delete(boolean mayWriteHero, ReportPortalUser user, MembershipDetails membership) {
    if (jobs.active(membership.getProjectId()).isPresent()) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT,
          "Demo data is being generated in this project. Wait until it is done.");
    }
    Optional<String> written = writtenPack(membership);
    if (written.isEmpty()) {
      LOGGER.info("No demo pack is generated in project '{}'; nothing deleted", membership.getProjectKey());
      return DeleteResult.none();
    }
    if (HERO_PACK.equals(written.get()) && !mayWriteHero) {
      throw new ReportPortalException(ErrorType.ACCESS_DENIED,
          "Only an organization manager or an administrator may delete the Full demo.");
    }
    return generator.delete(written.get(), user, membership);
  }

  private void checkPack(String packName, boolean mayWriteHero) {
    if (!PROJECT_PACKS.contains(packName) || !reader.packs().contains(packName)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Demo data '" + packName + "' is not available for a project; use one of " + PROJECT_PACKS.stream()
              .filter(reader.packs()::contains).toList() + ".");
    }
    if (HERO_PACK.equals(packName) && !mayWriteHero) {
      throw new ReportPortalException(ErrorType.ACCESS_DENIED,
          "Only an organization manager or an administrator may generate the Full demo.");
    }
  }

  /**
   * @return the other pack, which the job replaces
   */
  private Optional<String> checkWritable(String packName, boolean replace, MembershipDetails membership) {
    Optional<String> written = writtenPack(membership);
    if (written.isEmpty()) {
      return written;
    }
    if (written.get().equals(packName)) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT,
          "Demo data is already in the project. Delete it to generate it again.");
    }
    if (!replace) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT,
          LABELS.get(written.get()) + " is in the project. Replace it, or delete it first.");
    }
    return written;
  }
}
