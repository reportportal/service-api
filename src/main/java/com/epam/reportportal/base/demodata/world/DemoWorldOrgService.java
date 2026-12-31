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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.DASHBOARD;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.FILTER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.OWNED_ENTITY;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_MILESTONE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_PLAN;

import com.epam.reportportal.api.model.ProjectBase;
import com.epam.reportportal.base.core.project.OrganizationProjectHandler;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator.GenerationFailedException;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The organization part of the demo world, for administrators and organization managers: the projects of
 * {@code org.json} in an existing organization (never a new one: creating an organization needs the paid plugin),
 * each project with its pack. It creates, changes and deletes no user.
 *
 * <ul>
 *   <li>Projects with {@code createdByGenerator} are created; projects without it must exist. A project is identified
 *   by its name and slug (a project carries no field for a marker).</li>
 *   <li>Each project then gets its pack; a pack that is not bundled leaves the project empty and is noted.</li>
 * </ul>
 * Generation runs as a job ({@link DemoWorldJobs}); its pre-checks run before the job is queued.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldOrgService {

  /**
   * Slug of the organization every instance has (created by the 6.0 migration, kept by the demo flush).
   */
  public static final String DEFAULT_ORGANIZATION_SLUG = "my-organization";

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldOrgService.class);

  private final DemoWorldReader reader;
  private final DemoWorldGenerator generator;
  private final DemoWorldJobs jobs;
  private final DemoWorldDeleteService deleteService;
  private final OrganizationRepositoryCustom organizations;
  private final ProjectRepository projectRepository;
  private final OrganizationProjectHandler projectHandler;
  private final ProjectExtractor projectExtractor;
  private final DSLContext dsl;
  private final PlatformTransactionManager transactionManager;
  @PersistenceContext
  private EntityManager entityManager;

  /**
   * Checks that the world is not in the organization yet and queues its generation.
   *
   * @param orgId the organization, or {@code null} for the default one
   * @param admin the administrator or the manager of the organization; the data is written on their behalf
   * @return the queued job
   * @throws ReportPortalException 409 when demo projects exist already
   */
  public DemoJobStatus generate(Long orgId, ReportPortalUser admin) {
    Organization org = organization(orgId);
    DemoOrg world = reader.org();
    checkFree(world, org);
    return jobs.submit("world", -org.getId(), null, progress -> write(world, org, admin, progress));
  }

  /**
   * @throws ReportPortalException 409 that names every demo project the organization has already, one sentence each
   */
  private void checkFree(DemoOrg world, Organization org) {
    List<String> blockers = blockers(world, org);
    if (!blockers.isEmpty()) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT, String.join(" ", blockers));
    }
  }

  /**
   * The demo world of an organization: its projects, what would make a generation answer 409, and the
   * running world job.
   *
   * @param orgId the organization, or {@code null} for the default one
   * @return the status
   */
  public DemoWorldStatus status(Long orgId) {
    Organization org = organization(orgId);
    DemoOrg world = reader.org();
    List<DemoWorldStatus.Project> projects = new ArrayList<>();
    boolean generated = true;
    for (DemoOrg.Project spec : world.projects()) {
      Optional<Project> project = projectRepository.findBySlugAndOrganizationId(spec.slug(), org.getId());
      boolean demo = project.isPresent() && isDemo(spec, project.get());
      projects.add(new DemoWorldStatus.Project(spec.name(), spec.slug(), spec.pack(), project.isPresent(), demo));
      generated &= !spec.createdByGenerator() || project.isPresent();
    }
    return new DemoWorldStatus(new DemoWorldStatus.Organization(org.getId(), org.getName(), org.getSlug()),
        generated, projects, blockers(world, org), jobs.active(-org.getId()).orElse(null));
  }

  /**
   * Whether a project of the organization holds the world's demo data: a project the world creates counts while it
   * exists with the name and slug of {@code org.json}, also when its launches, runs and dashboards were deleted by hand
   * (the delete finds it the same way); a project the world only writes into counts while its pack is written.
   */
  private boolean isDemo(DemoOrg.Project spec, Project project) {
    if (spec.createdByGenerator()) {
      return spec.name().equals(project.getName());
    }
    return reader.packs().contains(spec.pack()) && deleteService.isWritten(reader.pack(spec.pack()),
        projectExtractor.extractProjectDetailsAdmin(project.getKey()));
  }

  /**
   * Everything that makes a generation answer 409, in the order it is checked: the projects the world creates that the
   * organization has already. Only this organization counts: demo data in another one never blocks.
   */
  private List<String> blockers(DemoOrg world, Organization org) {
    List<String> found = new ArrayList<>();
    for (DemoOrg.Project project : world.projects()) {
      Optional<Project> existing = projectRepository.findBySlugAndOrganizationId(project.slug(), org.getId());
      if (project.createdByGenerator() && existing.isPresent()) {
        found.add("The organization already has a project '" + project.name() + "'. Delete it to generate the demo "
            + "data.");
      }
    }
    return found;
  }

  private Map<String, Long> write(DemoOrg world, Organization org, ReportPortalUser admin, DemoProgress progress) {
    List<Long> createdProjects = new ArrayList<>();
    Map<String, Project> writtenIntoExisting = new LinkedHashMap<>();
    Map<String, Long> counts = new LinkedHashMap<>();
    try {
      progress.step("projects");
      Map<String, Project> projects = new LinkedHashMap<>();
      for (DemoOrg.Project spec : world.projects()) {
        if (spec.createdByGenerator()) {
          ProjectBase base = new ProjectBase();
          base.setName(spec.name());
          base.setSlug(spec.slug());
          createdProjects.add(inTransaction(() -> projectHandler.createProject(org.getId(), base)).getId());
        }
        projectRepository.findBySlugAndOrganizationId(spec.slug(), org.getId()).ifPresentOrElse(
            p -> projects.put(spec.slug(), p),
            () -> progress.note("Project '" + spec.name() + "' does not exist in the organization; it was skipped."));
      }
      int packs = 0;
      for (DemoOrg.Project spec : world.projects()) {
        Project project = projects.get(spec.slug());
        if (project == null) {
          continue;
        }
        if (!reader.packs().contains(spec.pack())) {
          progress.note("Project '" + spec.name() + "' stays empty: its demo data '" + spec.pack()
              + "' is not bundled with this server.");
          continue;
        }
        generator.generate(spec.pack(), true, admin, projectExtractor.extractProjectDetailsAdmin(project.getKey()),
            progress);
        if (!spec.createdByGenerator()) {
          writtenIntoExisting.put(spec.pack(), project);
        }
        packs++;
      }
      counts.put("projects", (long) createdProjects.size());
      counts.put("packs", (long) packs);
      return counts;
    } catch (RuntimeException e) {
      throw rollBack(org, admin, new Written(writtenIntoExisting, createdProjects), e);
    }
  }

  /**
   * What a world job wrote before it failed.
   *
   * @param packsInExistingProjects packs written completely into existing projects, by pack
   * @param projects                projects it created
   */
  private record Written(Map<String, Project> packsInExistingProjects, List<Long> projects) {

  }

  /**
   * A failed world job removes the packs it wrote into existing projects, and the projects it created; the pack that
   * failed was rolled back by the generator already.
   */
  private RuntimeException rollBack(Organization org, ReportPortalUser admin, Written written,
      RuntimeException cause) {
    LOGGER.warn("Demo world failed in organization '{}': {}; removing the demo data of {} existing project(s) and {} "
            + "project(s) it created", org.getSlug(), cause.getMessage(), written.packsInExistingProjects().size(),
        written.projects().size(), cause);
    try {
      detachLoadedEntities();
      written.packsInExistingProjects().forEach((pack, project) -> {
        generator.delete(pack, admin, projectExtractor.extractProjectDetailsAdmin(project.getKey()));
        detachLoadedEntities();
      });
      written.projects().forEach(id -> deleteProject(org, id));
      return new GenerationFailedException(new DemoWorldDeleteService.DeleteResult(0, 0, 0, 0, 0,
          new DemoWorldDeleteService.TmsCounts(0, 0, 0, 0, 0), List.of()), cause);
    } catch (RuntimeException e) {
      LOGGER.error("Rollback of the demo world in organization '{}' failed", org.getSlug(), e);
      cause.addSuppressed(e);
      return new GenerationFailedException(null, cause);
    }
  }

  /**
   * Checks that the world can be deleted and queues the deletion. The job deletes the demo data the world wrote into
   * existing projects (by markers, with the pack delete's rules; the project itself stays), the packs of the generated
   * projects and the generated projects; no user. It checks again before the first delete, since the projects may have
   * changed while it waited.
   *
   * @param orgId the organization, or {@code null} for the default one
   * @param admin the administrator or the manager of the organization; the data is written on their behalf
   * @return the queued job; its counts are {@code projects} and {@code existingProjects} deleted, and {@code kept};
   *     its notes say what was kept and why
   * @throws ReportPortalException 409, with nothing deleted, when a generated project holds an object that is not
   *                               demo data
   */
  public DemoJobStatus delete(Long orgId, ReportPortalUser admin) {
    Organization org = organization(orgId);
    DemoOrg world = reader.org();
    checkDeletable(world, org);
    return jobs.submit("world-delete", -org.getId(), null, progress -> deleteWorld(world, org, admin, progress));
  }

  private Map<String, Long> deleteWorld(DemoOrg world, Organization org, ReportPortalUser admin,
      DemoProgress progress) {
    WorldProjects projects = checkDeletable(world, org);
    List<String> kept = new ArrayList<>();
    progress.step("existing projects");
    List<String> cleaned = new ArrayList<>();
    projects.existing().forEach((spec, project) -> {
      if (reader.packs().contains(spec.pack())) {
        DemoWorldDeleteService.DeleteResult removed = generator.delete(spec.pack(), admin,
            projectExtractor.extractProjectDetailsAdmin(project.getKey()));
        cleaned.add(project.getName());
        removed.kept().forEach(k -> kept.add("Kept in project '" + project.getName() + "': " + k + "."));
        detachLoadedEntities();
      }
    });
    progress.step("projects");
    List<String> deleted = new ArrayList<>();
    projects.generated().forEach((spec, project) -> {
      if (reader.packs().contains(spec.pack())) {
        generator.delete(spec.pack(), admin, projectExtractor.extractProjectDetailsAdmin(project.getKey()));
      }
      detachLoadedEntities();
      deleteProject(org, project.getId());
      detachLoadedEntities();
      deleted.add(project.getName());
    });
    cleaned.forEach(name -> progress.note("Project '" + name + "' keeps its other data; its demo data was deleted."));
    kept.forEach(progress::note);
    LOGGER.warn("Demo world deleted from organization '{}': projects {}, demo data of existing projects {}; kept {}",
        org.getSlug(), deleted, cleaned, kept);
    Map<String, Long> counts = new LinkedHashMap<>();
    counts.put("projects", (long) deleted.size());
    counts.put("existingProjects", (long) cleaned.size());
    counts.put("kept", (long) kept.size());
    return counts;
  }

  /**
   * Finds the world's projects in the organization and checks the generated ones.
   *
   * @throws ReportPortalException 409 when a generated project holds an object that is not demo data
   */
  private WorldProjects checkDeletable(DemoOrg world, Organization org) {
    Map<DemoOrg.Project, Project> generated = new LinkedHashMap<>();
    Map<DemoOrg.Project, Project> existing = new LinkedHashMap<>();
    for (DemoOrg.Project spec : world.projects()) {
      projectRepository.findBySlugAndOrganizationId(spec.slug(), org.getId())
          .filter(p -> p.getName().equals(spec.name()))
          .ifPresent(p -> (spec.createdByGenerator() ? generated : existing).put(spec, p));
    }
    List<String> blocked = new ArrayList<>();
    generated.forEach((spec, project) -> {
      List<String> foreign = foreignObjects(project, spec.pack());
      if (!foreign.isEmpty()) {
        blocked.add("project '" + project.getName() + "' holds " + foreign.size() + " object(s) that are not demo "
            + "data, e.g. " + String.join(", ", foreign.subList(0, Math.min(3, foreign.size()))));
      }
    });
    if (!blocked.isEmpty()) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT, "Nothing was deleted: "
          + String.join("; ", blocked) + ". Delete those objects or keep the project.");
    }
    return new WorldProjects(generated, existing);
  }

  /**
   * The world's projects found in an organization.
   *
   * @param generated projects the world created
   * @param existing  projects the world wrote into
   */
  private record WorldProjects(Map<DemoOrg.Project, Project> generated, Map<DemoOrg.Project, Project> existing) {

  }

  /**
   * Everything in a generated project that its pack did not write, all of it, not one page: launches (manual runs
   * included) without the marker uuid, filters and dashboards without the marker, TMS cases outside the pack's external
   * ids, root folders without the folder marker, milestones and plans with other names.
   */
  List<String> foreignObjects(Project project, String packName) {
    DemoOrg.Markers markers = reader.org().markers();
    Long projectId = project.getId();
    List<String> found = new ArrayList<>();
    dsl.select(LAUNCH.NAME).from(LAUNCH)
        .where(LAUNCH.PROJECT_ID.eq(projectId).and(LAUNCH.UUID.notLike(markers.launchUuidPrefix() + "%")))
        .fetch(LAUNCH.NAME).forEach(n -> found.add("launch '" + n + "'"));
    dsl.select(FILTER.NAME).from(FILTER).join(OWNED_ENTITY).on(OWNED_ENTITY.ID.eq(FILTER.ID))
        .where(OWNED_ENTITY.PROJECT_ID.eq(projectId).and(DSL.coalesce(FILTER.DESCRIPTION, "")
            .notContains(markers.dashboardsAndFilters())))
        .fetch(FILTER.NAME).forEach(n -> found.add("filter '" + n + "'"));
    dsl.select(DASHBOARD.NAME).from(DASHBOARD).join(OWNED_ENTITY).on(OWNED_ENTITY.ID.eq(DASHBOARD.ID))
        .where(OWNED_ENTITY.PROJECT_ID.eq(projectId).and(DSL.coalesce(DASHBOARD.DESCRIPTION, "")
            .notContains(markers.dashboardsAndFilters())))
        .fetch(DASHBOARD.NAME).forEach(n -> found.add("dashboard '" + n + "'"));
    Optional<DemoTms> tms = reader.packs().contains(packName) ? Optional.of(reader.pack(packName).tms())
        : Optional.empty();
    Set<String> caseIds = tms.map(t -> t.cases().stream().map(DemoTms.Case::externalId).collect(Collectors.toSet()))
        .orElse(Set.of());
    dsl.select(TMS_TEST_CASE.NAME, TMS_TEST_CASE.EXTERNAL_ID).from(TMS_TEST_CASE)
        .where(TMS_TEST_CASE.PROJECT_ID.eq(projectId)).fetch()
        .forEach(r -> {
          if (r.value2() == null || !caseIds.contains(r.value2())) {
            found.add("test case '" + r.value1() + "'");
          }
        });
    dsl.select(TMS_TEST_FOLDER.NAME, TMS_TEST_FOLDER.DESCRIPTION).from(TMS_TEST_FOLDER)
        .where(TMS_TEST_FOLDER.PROJECT_ID.eq(projectId).and(TMS_TEST_FOLDER.PARENT_ID.isNull())).fetch()
        .forEach(r -> {
          if (r.value2() == null || !r.value2().startsWith(markers.folderDescriptionPrefix())) {
            found.add("folder '" + r.value1() + "'");
          }
        });
    Set<String> milestones = tms.map(t -> t.milestones().stream().map(DemoTms.Milestone::name)
        .collect(Collectors.toSet())).orElse(Set.of());
    dsl.select(TMS_MILESTONE.NAME).from(TMS_MILESTONE).where(TMS_MILESTONE.PROJECT_ID.eq(projectId))
        .fetch(TMS_MILESTONE.NAME).stream().filter(n -> !milestones.contains(n))
        .forEach(n -> found.add("milestone '" + n + "'"));
    Set<String> plans = tms.map(t -> t.plans().stream().map(DemoTms.Plan::name).collect(Collectors.toSet()))
        .orElse(Set.of());
    dsl.select(TMS_TEST_PLAN.NAME).from(TMS_TEST_PLAN).where(TMS_TEST_PLAN.PROJECT_ID.eq(projectId))
        .fetch(TMS_TEST_PLAN.NAME).stream().filter(n -> !plans.contains(n))
        .forEach(n -> found.add("plan '" + n + "'"));
    return found;
  }

  /**
   * The job thread has neither the request's transaction (the controllers of these handlers are transactional) nor its
   * open session in view: each create and delete of a project runs in its own transaction, as it does behind
   * its endpoint. The project delete, for one, loads the project and then reads its lazy parts.
   */
  private <T> T inTransaction(Supplier<T> work) {
    return new TransactionTemplate(transactionManager).execute(status -> work.get());
  }

  private void deleteProject(Organization org, Long projectId) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> projectHandler.deleteProject(org.getId(), projectId));
  }

  /**
   * The steps load entities into the request's persistence context (open session in view), and a later step deletes
   * what they reference; each step must load afresh.
   */
  private void detachLoadedEntities() {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      entityManager.flush();
    }
    entityManager.clear();
  }

  private Organization organization(Long orgId) {
    if (orgId != null) {
      return organizations.findById(orgId)
          .orElseThrow(() -> new ReportPortalException(ErrorType.ORGANIZATION_NOT_FOUND, orgId));
    }
    return organizations.findOrganizationBySlug(DEFAULT_ORGANIZATION_SLUG)
        .filter(o -> o.getOrganizationType() != OrganizationType.PERSONAL)
        .orElseThrow(() -> new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "The default organization '" + DEFAULT_ORGANIZATION_SLUG + "' does not exist; give the organization id."));
  }
}
