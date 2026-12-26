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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The rules of {@link DemoProjectPacks} that need no database: which pack counts as written, and who may delete it.
 */
class DemoProjectPacksUnitTest {

  private final DemoWorldReader reader = mock(DemoWorldReader.class);
  private final DemoWorldGenerator generator = mock(DemoWorldGenerator.class);
  private final DemoWorldDeleteService deleteService = mock(DemoWorldDeleteService.class);
  private final DemoWorldJobs jobs = mock(DemoWorldJobs.class);
  private final DemoProjectPacks packs = new DemoProjectPacks(reader, generator, deleteService, jobs);
  private final ReportPortalUser user = mock(ReportPortalUser.class);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(7L).withProjectKey("p")
      .build();
  private final DemoPack start = mock(DemoPack.class);
  private final DemoPack hero = mock(DemoPack.class);

  @BeforeEach
  void bundled() {
    when(reader.packs()).thenReturn(List.of("hero", "start", "team"));
    when(reader.pack("start")).thenReturn(start);
    when(reader.pack("hero")).thenReturn(hero);
    when(jobs.active(7L)).thenReturn(Optional.empty());
  }

  @Test
  void theHeroIsCheckedFirstBecauseItHoldsTheStartLibrary() {
    when(deleteService.isWritten(hero, membership)).thenReturn(true);
    when(deleteService.isWritten(start, membership)).thenReturn(true);

    assertThat(packs.writtenPack(membership)).contains("hero");
  }

  @Test
  void deletingTheFullDemoNeedsTheRole() {
    when(deleteService.isWritten(hero, membership)).thenReturn(true);

    assertThatThrownBy(() -> packs.delete(false, user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.ACCESS_DENIED));
    verify(generator, never()).delete(anyString(), any(), any());
  }

  @Test
  void anEditorDeletesTheQuickSample() {
    when(deleteService.isWritten(start, membership)).thenReturn(true);
    DeleteResult result = DeleteResult.none();
    when(generator.delete(eq("start"), any(), any())).thenReturn(result);

    assertThat(packs.delete(false, user, membership)).isSameAs(result);
  }

  @Test
  void nothingWrittenDeletesNothing() {
    DeleteResult result = packs.delete(true, user, membership);

    assertThat(result.launches()).isZero();
    assertThat(result.kept()).isEmpty();
    verify(generator, never()).delete(anyString(), any(), any());
  }

  @Test
  void noDeleteWhileAJobOfTheProjectRuns() {
    when(jobs.active(7L)).thenReturn(Optional.of(new DemoJobStatus(UUID.randomUUID(), "start-pack", "p",
        DemoJobStatus.State.RUNNING, "launches", List.of("settings"), 1, 5, Map.of(), List.of(), null, Instant.now(), null)));

    assertThatThrownBy(() -> packs.delete(true, user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_CONFLICT));
  }
}
