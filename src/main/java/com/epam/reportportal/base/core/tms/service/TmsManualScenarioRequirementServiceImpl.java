package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioRequirementMapper;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsManualScenarioRequirementRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenario;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenarioRequirement;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TmsManualScenarioRequirementServiceImpl implements
    TmsManualScenarioRequirementService {

  private final TmsManualScenarioRequirementRepository tmsManualScenarioRequirementRepository;
  private final TmsManualScenarioRequirementMapper tmsManualScenarioRequirementMapper;

  @Override
  @Transactional
  public void createRequirements(TmsManualScenario tmsManualScenario,
      List<TmsRequirementRQ> requirements) {
    log.debug("Creating requirements for manual scenario: {}", tmsManualScenario.getId());

    if (CollectionUtils.isEmpty(requirements)) {
      log.debug("No requirements data provided for manual scenario: {}",
          tmsManualScenario.getId());
      return;
    }

    var requestedIds = requirements.stream()
        .map(TmsRequirementRQ::getId)
        .filter(StringUtils::isNotBlank)
        .toList();

    var existingById = tmsManualScenarioRequirementRepository.findAllById(requestedIds)
        .stream()
        .collect(Collectors.toMap(TmsManualScenarioRequirement::getId, Function.identity()));

    var entities = new ArrayList<TmsManualScenarioRequirement>();
    for (int i = 0; i < requirements.size(); i++) {
      var requirementRQ = requirements.get(i);
      var existing = existingById.get(requirementRQ.getId());
      if (existing != null) {
        verifyBelongsToScenario(existing, tmsManualScenario);
        existing.setValue(requirementRQ.getValue());
        existing.setNumber(i);
        entities.add(existing);
      } else {
        var entity = tmsManualScenarioRequirementMapper.toEntity(requirementRQ);
        assignIdIfMissing(entity);
        entity.setManualScenario(tmsManualScenario);
        entity.setNumber(i);
        entities.add(entity);
      }
    }

    tmsManualScenario.setRequirements(tmsManualScenarioRequirementRepository.saveAll(entities));

    log.debug("Created {} requirements for manual scenario: {}",
        entities.size(), tmsManualScenario.getId());
  }

  @Override
  @Transactional
  public void createRequirementsBatch(List<TmsManualScenario> manualScenarios,
      List<List<TmsRequirementRQ>> requirementsPerScenario) {

    var pending = new ArrayList<PendingRequirement>();
    for (int i = 0; i < manualScenarios.size(); i++) {
      var requirements = requirementsPerScenario.get(i);
      if (CollectionUtils.isEmpty(requirements)) {
        continue;
      }
      var scenario = manualScenarios.get(i);
      for (int number = 0; number < requirements.size(); number++) {
        pending.add(new PendingRequirement(scenario, requirements.get(number), number));
      }
    }

    if (pending.isEmpty()) {
      return;
    }

    var requestedIds = pending.stream()
        .map(p -> p.rq().getId())
        .filter(StringUtils::isNotBlank)
        .toList();

    var existingById = requestedIds.isEmpty()
        ? Map.<String, TmsManualScenarioRequirement>of()
        : tmsManualScenarioRequirementRepository.findAllById(requestedIds)
            .stream()
            .collect(Collectors.toMap(TmsManualScenarioRequirement::getId, Function.identity()));

    var entitiesByScenario =
        new LinkedHashMap<TmsManualScenario, List<TmsManualScenarioRequirement>>();
    var allEntities = new ArrayList<TmsManualScenarioRequirement>();

    for (var p : pending) {
      var existing = StringUtils.isBlank(p.rq().getId()) ? null
          : existingById.get(p.rq().getId());
      TmsManualScenarioRequirement entity;
      if (existing != null) {
        verifyBelongsToScenario(existing, p.scenario());
        existing.setValue(p.rq().getValue());
        existing.setNumber(p.number());
        entity = existing;
      } else {
        entity = tmsManualScenarioRequirementMapper.toEntity(p.rq());
        assignIdIfMissing(entity);
        entity.setManualScenario(p.scenario());
        entity.setNumber(p.number());
      }
      allEntities.add(entity);
      entitiesByScenario.computeIfAbsent(p.scenario(), k -> new ArrayList<>()).add(entity);
    }

    tmsManualScenarioRequirementRepository.saveAll(allEntities);
    entitiesByScenario.forEach(TmsManualScenario::setRequirements);

    log.debug("Created {} requirements across {} manual scenarios",
        allEntities.size(), entitiesByScenario.size());
  }

  @Override
  @Transactional
  public void updateRequirements(TmsManualScenario manualScenario,
      List<TmsRequirementRQ> requirements) {
    log.debug("Updating requirements for manual scenario: {}", manualScenario.getId());

    // Delete all existing requirements for this manual scenario
    if (CollectionUtils.isNotEmpty(manualScenario.getRequirements())) {
      tmsManualScenarioRequirementRepository.deleteAll(
        manualScenario.getRequirements()
      );
      manualScenario.setRequirements(null);
    }

    if (CollectionUtils.isNotEmpty(requirements)) {
      createRequirements(manualScenario, requirements);
    }

    log.debug("Updated requirements for manual scenario: {}", manualScenario.getId());
  }

  @Override
  @Transactional
  public void patchRequirements(TmsManualScenario existingManualScenario,
      List<TmsRequirementRQ> requirements) {
    log.debug("Patching requirements for manual scenario: {}", existingManualScenario.getId());

    // An absent field keeps the saved requirements
    if (requirements == null) {
      log.debug("No requirements data provided for patching manual scenario: {}",
          existingManualScenario.getId());
      return;
    }

    var existingRequirementsList = tmsManualScenarioRequirementRepository
        .findByManualScenarioIdOrderByNumberAsc(existingManualScenario.getId());

    // The list is the full set of requirements: saved ones missing from it are removed, an empty
    // list removes them all
    var requestedIds = requirements.stream()
        .map(TmsRequirementRQ::getId)
        .filter(StringUtils::isNotBlank)
        .collect(Collectors.toSet());
    var removed = existingRequirementsList.stream()
        .filter(existing -> !requestedIds.contains(existing.getId()))
        .toList();
    if (!removed.isEmpty()) {
      tmsManualScenarioRequirementRepository.deleteAll(removed);
      var removedIds = removed.stream()
          .map(TmsManualScenarioRequirement::getId)
          .collect(Collectors.toSet());
      if (existingManualScenario.getRequirements() != null) {
        existingManualScenario.getRequirements().removeIf(r -> removedIds.contains(r.getId()));
      }
    }

    // Build a map of existing requirements by id for efficient lookup
    var existingRequirements = existingRequirementsList.stream()
        .collect(Collectors.toMap(TmsManualScenarioRequirement::getId, Function.identity()));

    int maxNumber = existingRequirementsList.stream()
        .mapToInt(TmsManualScenarioRequirement::getNumber)
        .max()
        .orElse(-1);

    var entitiesToSave = new ArrayList<TmsManualScenarioRequirement>();
    for (var requirementRQ : requirements) {
      var existing = existingRequirements.get(requirementRQ.getId());
      if (existing != null) {
        // If requirement with this id already exists — update only its value, preserve number
        existing.setValue(requirementRQ.getValue());
        entitiesToSave.add(existing);
      } else {
        // The id is the primary key: an id used by another scenario is a conflict, it is never
        // moved over to this scenario
        if (StringUtils.isNotBlank(requirementRQ.getId())
            && tmsManualScenarioRequirementRepository.existsById(requirementRQ.getId())) {
          throw requirementIdConflict(requirementRQ.getId());
        }
        var entity = tmsManualScenarioRequirementMapper.toEntity(requirementRQ);
        assignIdIfMissing(entity);
        entity.setManualScenario(existingManualScenario);
        entity.setNumber(++maxNumber);
        entitiesToSave.add(entity);
      }
    }

    var saved = entitiesToSave.isEmpty()
        ? List.<TmsManualScenarioRequirement>of()
        : tmsManualScenarioRequirementRepository.saveAll(entitiesToSave);
    if (existingManualScenario.getRequirements() == null) {
      existingManualScenario.setRequirements(new ArrayList<>());
    }
    var scenarioRequirements = existingManualScenario.getRequirements();
    // Updated existing requirements are the same managed instances already in the collection, so
    // only the ones it does not hold yet (newly created) are appended
    var presentIds = scenarioRequirements.stream()
        .map(TmsManualScenarioRequirement::getId)
        .collect(Collectors.toCollection(HashSet::new));
    var added = false;
    for (var requirement : saved) {
      if (presentIds.add(requirement.getId())) {
        scenarioRequirements.add(requirement);
        added = true;
      }
    }
    if (added) {
      scenarioRequirements.sort(Comparator.comparing(TmsManualScenarioRequirement::getNumber));
    }

    log.debug("Patched {} requirements for manual scenario: {}",
        entitiesToSave.size(), existingManualScenario.getId());
  }

  @Override
  @Transactional
  public void deleteAllByTestCaseId(Long testCaseId) {
    log.debug("Deleting all requirements by test case ID: {}", testCaseId);

    if (testCaseId == null) {
      log.warn("Test case ID is null, skipping delete operation");
      return;
    }

    tmsManualScenarioRequirementRepository.deleteAllByTestCaseId(testCaseId);

    log.debug("Deleted all requirements for test case: {}", testCaseId);
  }

  @Override
  @Transactional
  public void deleteAllByTestCaseIds(List<Long> testCaseIds) {
    log.debug("Deleting all requirements by test case IDs: {}", testCaseIds);

    if (CollectionUtils.isEmpty(testCaseIds)) {
      log.debug("Test case IDs list is empty, skipping delete operation");
      return;
    }

    tmsManualScenarioRequirementRepository.deleteAllByTestCaseIds(testCaseIds);

    log.debug("Deleted all requirements for {} test cases", testCaseIds.size());
  }

  @Override
  @Transactional
  public void deleteAllByTestFolderId(Long projectId, Long folderId) {
    log.debug("Deleting all requirements by project: {} and folder: {}", projectId, folderId);

    if (projectId == null || folderId == null) {
      log.warn("Project ID or folder ID is null, skipping delete operation");
      return;
    }

    tmsManualScenarioRequirementRepository.deleteAllByTestFolderId(projectId, folderId);

    log.debug("Deleted all requirements for project: {} and folder: {}", projectId, folderId);
  }

  @Override
  @Transactional
  public void duplicateRequirements(TmsManualScenario originalScenario,
      TmsManualScenario duplicatedScenario) {
    log.debug("Duplicating requirements from manual scenario: {} to: {}",
        originalScenario.getId(), duplicatedScenario.getId());

    var originalRequirements = originalScenario.getRequirements();
    if (CollectionUtils.isEmpty(originalRequirements)) {
      log.debug("No requirements to duplicate for manual scenario: {}",
          originalScenario.getId());
      return;
    }

    var duplicatedEntities = originalRequirements.stream()
        .sorted(Comparator.comparing(TmsManualScenarioRequirement::getNumber))
        .map(original -> {
          var duplicated = tmsManualScenarioRequirementMapper.duplicate(original);
          // The id is the table's primary key and an opaque UUID (see the CSV importer and the
          // sync mapper), so the copy gets a fresh one
          duplicated.setId(UUID.randomUUID().toString());
          duplicated.setManualScenario(duplicatedScenario);
          return duplicated;
        })
        .toList();

    // Copied into a mutable list: Hibernate adopts the list itself when it wraps the collection
    duplicatedScenario.setRequirements(
        new ArrayList<>(tmsManualScenarioRequirementRepository.saveAll(duplicatedEntities)));

    log.debug("Duplicated {} requirements from manual scenario: {} to: {}",
        duplicatedEntities.size(), originalScenario.getId(), duplicatedScenario.getId());
  }

  /**
   * The id is the table's primary key. A client may omit it (or send a blank one) for a new
   * requirement, in which case the server mints an opaque UUID; a client-supplied id is kept.
   */
  private static void assignIdIfMissing(TmsManualScenarioRequirement entity) {
    if (StringUtils.isBlank(entity.getId())) {
      entity.setId(UUID.randomUUID().toString());
    }
  }

  /**
   * Requirement ids are client-supplied and are the table's primary key, so a requirement found by
   * id may belong to another scenario (or project). It is reused only for its own scenario.
   */
  private static void verifyBelongsToScenario(TmsManualScenarioRequirement existing,
      TmsManualScenario scenario) {
    if (existing.getManualScenario() == null || scenario.getId() == null
        || !Objects.equals(existing.getManualScenario().getId(), scenario.getId())) {
      throw requirementIdConflict(existing.getId());
    }
  }

  private static ReportPortalException requirementIdConflict(String requirementId) {
    return new ReportPortalException(ErrorType.RESOURCE_ALREADY_EXISTS,
        "Requirement with id: " + requirementId);
  }

  private record PendingRequirement(TmsManualScenario scenario, TmsRequirementRQ rq, int number) {

  }
}
