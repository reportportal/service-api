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

import com.epam.reportportal.base.demodata.world.DemoJobStatus.State;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator.GenerationFailedException;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator.Generated;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.stereotype.Service;

/**
 * Background jobs for demo world writes that are too big for a request. The registry lives in memory:
 * <ul>
 *   <li>one job runs at a time per instance (a single-thread executor), a few may wait, and a full queue is an
 *   error;</li>
 *   <li>one job per project at a time: a second submission for a project with a queued or running job answers 409,
 *   and a PostgreSQL advisory lock ({@link DemoProjectLock}) keeps another instance out of the same project;</li>
 *   <li>a job reports its step and launch progress, and ends as {@code DONE}, {@code FAILED} or
 *   {@code ROLLED_BACK} with counts; the last {@value #KEPT_FINISHED} finished jobs are kept.</li>
 * </ul>
 * Jobs are lost on restart; a job that was running then leaves what the pack delete can remove.
 */
@Service
public class DemoWorldJobs {

  /**
   * Finished jobs kept for their status.
   */
  public static final int KEPT_FINISHED = 100;

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldJobs.class);

  private final ThreadPoolTaskExecutor executor;
  private final DemoProjectLock projectLock;
  private final DemoWorldGenerator generator;
  private final Clock clock = Clock.systemUTC();
  private final Map<UUID, Job> jobs = new ConcurrentHashMap<>();
  private final Map<Long, UUID> activeByProject = new ConcurrentHashMap<>();

  /**
   * @param executor    the dedicated executor
   * @param projectLock the cross-instance project lock
   * @param generator   writes the start pack
   */
  public DemoWorldJobs(@Qualifier(DemoWorldJobConfiguration.EXECUTOR) ThreadPoolTaskExecutor executor,
      DemoProjectLock projectLock, DemoWorldGenerator generator) {
    this.executor = executor;
    this.projectLock = projectLock;
    this.generator = generator;
  }

  /**
   * The work of a job.
   */
  @FunctionalInterface
  public interface Work {

    /**
     * @param progress where the work reports its progress
     * @return what the work wrote, by name
     */
    Map<String, Long> run(DemoProgress progress);
  }

  /**
   * Generates the start pack in the background, the internal API the world and hero endpoints build on.
   *
   * @param user       the user the data is made by
   * @param membership the target project
   * @return the queued job
   */
  public DemoJobStatus submitStartPack(ReportPortalUser user, MembershipDetails membership) {
    return submit("start-pack", membership, progress -> counts(generator.generate(true, user, membership, progress)));
  }

  /**
   * @param kind       what the job writes
   * @param membership the target project
   * @param work       the work
   * @return the queued job
   * @throws ReportPortalException 409 when a job for the project is queued or running here or on another instance;
   *                               {@link ErrorType#DEMO_DATA_BUSY} (503) when the queue is full
   */
  public DemoJobStatus submit(String kind, MembershipDetails membership, Work work) {
    return submit(kind, membership.getProjectId(), membership.getProjectKey(), work);
  }

  /**
   * @param kind       what the job writes
   * @param lockKey    what the job locks: a project id, or a negative organization id for a world job
   * @param projectKey the project shown in the status, or {@code null} for a world job (visible to administrators
   *                   and to the managers of its organization)
   * @param work       the work; it runs with the security context of the caller
   * @return the queued job
   */
  public DemoJobStatus submit(String kind, long lockKey, String projectKey, Work work) {
    long projectId = lockKey;
    UUID id = UUID.randomUUID();
    String what = projectKey == null ? "The demo world of this organization is already being generated or deleted"
        : "Demo data is already being generated in this project";
    if (activeByProject.putIfAbsent(projectId, id) != null) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT, what + ". Wait until it is done.");
    }
    DemoProjectLock.Held lock;
    try {
      lock = projectLock.tryLock(projectId).orElseThrow(() -> new ReportPortalException(
          ErrorType.DEMO_DATA_CONFLICT,
          what + " on another server. Wait until it is done."));
    } catch (RuntimeException e) {
      activeByProject.remove(projectId, id);
      throw e;
    }
    Job job = new Job(id, kind, projectKey, lockKey, clock.instant());
    jobs.put(id, job);
    try {
      executor.execute(new DelegatingSecurityContextRunnable(() -> run(job, work, lock, projectId)));
    } catch (TaskRejectedException e) {
      jobs.remove(id);
      activeByProject.remove(projectId, id);
      lock.close();
      throw new ReportPortalException(ErrorType.DEMO_DATA_BUSY,
          "Too many demo data requests are waiting. Try again in a few minutes.");
    }
    prune();
    return job.status();
  }

  /**
   * @param id job id
   * @return the job's status, if the job is known
   */
  public Optional<DemoJobStatus> get(UUID id) {
    return Optional.ofNullable(jobs.get(id)).map(Job::status);
  }

  /**
   * @param id job id
   * @return the organization of a world job; empty for a project job or an unknown job
   */
  public Optional<Long> organizationOf(UUID id) {
    return Optional.ofNullable(jobs.get(id)).filter(job -> job.projectKey == null && job.lockKey < 0)
        .map(job -> -job.lockKey);
  }

  /**
   * @param lockKey a project id, or a negative organization id for a world job
   * @return the queued or running job on this instance that holds the key, if any
   */
  public Optional<DemoJobStatus> active(long lockKey) {
    return Optional.ofNullable(activeByProject.get(lockKey)).map(jobs::get).map(Job::status)
        .filter(status -> !status.state().isFinal());
  }

  /**
   * Runs the work, frees the project, then publishes the final state: a caller that sees the final state may submit
   * the next job for the project at once.
   */
  private void run(Job job, Work work, DemoProjectLock.Held lock, long projectId) {
    Runnable outcome;
    try {
      job.start();
      Map<String, Long> written = work.run(job);
      outcome = () -> job.done(written, clock.instant());
    } catch (GenerationFailedException e) {
      LOGGER.warn("Demo data job {} in project {} failed", job.id, job.projectKey, e);
      State state = e.isRolledBack() ? State.ROLLED_BACK : State.FAILED;
      Map<String, Long> removed = counts(e.getRemoved());
      outcome = () -> job.failed(state, e.getMessage(), removed, clock.instant());
    } catch (RuntimeException e) {
      LOGGER.warn("Demo data job {} in project {} failed", job.id, job.projectKey, e);
      outcome = () -> job.failed(State.FAILED, e.getMessage(), Map.of(), clock.instant());
    } finally {
      lock.close();
      activeByProject.remove(projectId, job.id);
    }
    outcome.run();
  }

  private void prune() {
    List<Job> finished = jobs.values().stream().filter(j -> j.status().state().isFinal())
        .sorted(Comparator.comparing((Job j) -> j.status().finishedAt())).toList();
    for (int i = 0; i < finished.size() - KEPT_FINISHED; i++) {
      jobs.remove(finished.get(i).id);
    }
  }

  static Map<String, Long> counts(Generated generated) {
    Map<String, Long> counts = new LinkedHashMap<>();
    counts.put("launches", (long) generated.launchIds().size());
    counts.put("dashboards", generated.dashboards() == null ? 0L : generated.dashboards().dashboardIds().size());
    counts.put("filters", generated.dashboards() == null ? 0L : generated.dashboards().filterIds().size());
    counts.put("milestones", (long) generated.runs().calendar().milestoneIds().size());
    counts.put("plans", (long) generated.runs().calendar().planIds().size());
    counts.put("runs", (long) generated.runs().launchIds().size());
    return counts;
  }

  private static Map<String, Long> counts(DeleteResult removed) {
    if (removed == null) {
      return Map.of();
    }
    Map<String, Long> counts = new LinkedHashMap<>();
    counts.put("launches", (long) removed.launches());
    counts.put("dashboards", (long) removed.dashboards());
    counts.put("filters", (long) removed.filters());
    counts.put("patterns", (long) removed.patterns());
    counts.put("subtypes", (long) removed.subtypes());
    counts.put("runs", (long) removed.tms().runs());
    counts.put("plans", (long) removed.tms().plans());
    counts.put("milestones", (long) removed.tms().milestones());
    counts.put("cases", (long) removed.tms().cases());
    counts.put("folders", (long) removed.tms().folders());
    return counts;
  }

  /**
   * A job and its progress; updated by the job's thread, read by request threads.
   */
  private static final class Job implements DemoProgress {

    private final UUID id;
    private final String kind;
    private final String projectKey;
    private final long lockKey;
    private final Instant submittedAt;
    private final List<String> steps = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private State state = State.QUEUED;
    private String step;
    private int launchesDone;
    private int launchesTotal;
    private Map<String, Long> counts = Map.of();
    private String message;
    private Instant finishedAt;

    private Job(UUID id, String kind, String projectKey, long lockKey, Instant submittedAt) {
      this.id = id;
      this.kind = kind;
      this.projectKey = projectKey;
      this.lockKey = lockKey;
      this.submittedAt = submittedAt;
    }

    synchronized void start() {
      state = State.RUNNING;
    }

    @Override
    public synchronized void step(String name) {
      step = name;
      steps.add(name);
    }

    @Override
    public synchronized void launch(int done, int total) {
      launchesDone = done;
      launchesTotal = total;
    }

    @Override
    public synchronized void note(String note) {
      notes.add(note);
    }

    synchronized void done(Map<String, Long> written, Instant at) {
      state = State.DONE;
      counts = Map.copyOf(written);
      finishedAt = at;
    }

    synchronized void failed(State finalState, String error, Map<String, Long> removed, Instant at) {
      state = finalState;
      message = error;
      counts = Map.copyOf(removed);
      finishedAt = at;
    }

    synchronized DemoJobStatus status() {
      return new DemoJobStatus(id, kind, projectKey, state, step, List.copyOf(steps), launchesDone, launchesTotal,
          counts, List.copyOf(notes), message, submittedAt, finishedAt);
    }
  }
}
