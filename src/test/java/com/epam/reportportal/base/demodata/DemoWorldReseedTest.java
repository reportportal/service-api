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


package com.epam.reportportal.base.demodata;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.util.FeatureFlagHandler;
import com.epam.reportportal.base.job.service.DemoWorldReseedService;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The reseed after the nightly flush, on a thread without a user, like the scheduler's: the whole world, Demo
 * Quality Hub with the hero pack included, into the organization set by its slug. The flush itself is not run:
 * it wipes every organization, project and user but the preset ones, and the test database is shared.
 */
class DemoWorldReseedTest extends DemoWorldTestSupport {

  @Autowired
  private DemoWorldReseedService configured;

  @Autowired
  private UserRepository userRepository;

  @Autowired
  private FeatureFlagHandler featureFlagHandler;

  @Autowired
  private OrganizationRepositoryCustom organizations;

  @Autowired
  private OrganizationRepository organizationRepository;

  @Test
  void offByDefault() throws Exception {
    long users = count("SELECT count(*) FROM users");
    assertThat(onSchedulerThread(configured)).isEmpty();
    for (DemoOrg.Project project : reader.org().projects()) {
      assertThat(count("SELECT count(*) FROM project WHERE slug = ? AND organization_id = ?", project.slug(), orgId))
          .as(project.slug()).isZero();
    }
    assertThat(count("SELECT count(*) FROM users")).isEqualTo(users);
  }

  @Test
  void switchedOnItGeneratesTheWorldIntoTheDefaultOrganization() throws Exception {
    DemoWorldReseedService reseed = new DemoWorldReseedService(worldService, userRepository, organizations,
        organizationRepository, featureFlagHandler, true, "my-organization");
    long users = count("SELECT count(*) FROM users");
    DemoJobStatus queued = onSchedulerThread(reseed).orElseThrow();
    DemoJobStatus done = await(queued.id());
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);

    DemoOrg world = reader.org();
    assertThat(count("SELECT count(*) FROM users")).as("the reseed creates no user").isEqualTo(users);
    assertThat(done.counts()).containsEntry("projects", (long) world.projects().size())
        .containsEntry("packs", (long) world.projects().size());
    assertThat(world.projects()).extracting(DemoOrg.Project::pack).contains("hero");
    for (DemoOrg.Project project : world.projects()) {
      assertThat(count("SELECT count(*) FROM launch l JOIN project p ON p.id = l.project_id WHERE p.slug = ? "
          + "AND p.organization_id = ? AND l.test_plan_id IS NULL", project.slug(), orgId)).as(project.slug())
          .isEqualTo(reader.manifest().counts().packs().get(project.pack()).get("launches"));
    }
  }

  private static Optional<DemoJobStatus> onSchedulerThread(DemoWorldReseedService reseed) throws Exception {
    AtomicReference<Optional<DemoJobStatus>> result = new AtomicReference<>();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread thread = new Thread(() -> {
      SecurityContextHolder.clearContext();
      try {
        result.set(reseed.reseed());
      } catch (Throwable e) {
        failure.set(e);
      }
    });
    thread.start();
    thread.join();
    if (failure.get() != null) {
      throw new AssertionError(failure.get());
    }
    return result.get();
  }
}
