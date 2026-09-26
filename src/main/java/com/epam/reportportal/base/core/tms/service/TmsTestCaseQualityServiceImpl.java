package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationMetadataRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseMetricsRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseQualityScoreRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.aifactory.PipelineIterationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.PipelineStageTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsQualityStandardCriterionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseGenerationMetadataRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseQualityScoreRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseVersionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.aifactory.PipelineIteration;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQualityStandardCriterion;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseGenerationMetadata;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseQualityScore;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TmsTestCaseQualityServiceImpl implements TmsTestCaseQualityService {

  private final TmsTestCaseQualityScoreRepository tmsTestCaseQualityScoreRepository;
  private final TmsTestCaseGenerationMetadataRepository tmsTestCaseGenerationMetadataRepository;
  private final TmsQualityStandardCriterionRepository tmsQualityStandardCriterionRepository;
  private final PipelineIterationRepository pipelineIterationRepository;
  private final PipelineStageTestCaseRepository stageTestCaseRepository;
  private final TmsTestCaseVersionRepository tmsTestCaseVersionRepository;

  @Override
  public boolean hasAiSignal(List<TmsTestCaseQualityScoreRQ> qualityScores, TmsTestCaseGenerationMetadataRQ generation) {
    return CollectionUtils.isNotEmpty(qualityScores) || generation != null;
  }

  @Override
  public void applyQualityScores(Long projectId, TmsTestCaseVersion version, List<TmsTestCaseQualityScoreRQ> qualityScores) {
    if (qualityScores == null) {
      return;
    }
    // serializes two requests that score the same version, so neither deletes the rows the other just wrote
    tmsTestCaseVersionRepository.findByIdForUpdate(version.getId());
    var resolved = resolveCriteria(projectId, qualityScores);
    validateNoDuplicateCriteria(resolved.stream().map(entry -> entry.getKey().getId()).toList());
    tmsTestCaseQualityScoreRepository.deleteByTestCaseVersionId(version.getId());
    var now = Instant.now();
    var scores = resolved.stream()
        .map(entry -> {
          var criterion = entry.getKey();
          var rq = entry.getValue();
          validateScoreInRange(rq, criterion);
          var score = new TmsTestCaseQualityScore();
          score.setTestCaseVersion(version);
          score.setCriterion(criterion);
          score.setScore(rq.getScore());
          score.setEvaluatedAt(now);
          // the score points at the iteration that produced the version it grades, when there is one
          score.setPipelineIterationId(version.getPipelineIterationId());
          return score;
        })
        .collect(Collectors.toList());
    tmsTestCaseQualityScoreRepository.saveAll(scores);
  }

  /**
   * Finds the criterion of every score. A score names its criterion either by id or by the criterion's stable key -
   * exactly one. Criteria the project's standard does not have are collected and refused together with 400, so the
   * caller sees every wrong one and the keys it may use.
   * <p>
   * Example: {@code criterionKey: "expected_result"} when the standard has {@code expected_results} answers
   * {@code Unknown quality criteria: [key 'expected_result']. Known: [atomicity, clear_steps, expected_results]}.
   */
  private List<Map.Entry<TmsQualityStandardCriterion, TmsTestCaseQualityScoreRQ>> resolveCriteria(Long projectId,
      List<TmsTestCaseQualityScoreRQ> qualityScores) {
    var resolved = new ArrayList<Map.Entry<TmsQualityStandardCriterion, TmsTestCaseQualityScoreRQ>>();
    var unknown = new ArrayList<String>();
    for (var rq : qualityScores) {
      var hasId = rq.getCriterionId() != null;
      var hasKey = rq.getCriterionKey() != null && !rq.getCriterionKey().isBlank();
      if (hasId == hasKey) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "Exactly one of 'criterionId' and 'criterionKey' must be set for each quality score");
      }
      var criterion = hasId
          ? tmsQualityStandardCriterionRepository.findByIdAndStandard_ProjectId(rq.getCriterionId(), projectId)
          : tmsQualityStandardCriterionRepository.findByKeyAndStandard_ProjectId(rq.getCriterionKey(), projectId);
      if (criterion.isPresent()) {
        resolved.add(Map.entry(criterion.get(), rq));
      } else {
        unknown.add(hasId ? "id " + rq.getCriterionId() : "key '" + rq.getCriterionKey() + "'");
      }
    }
    if (!unknown.isEmpty()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Unknown quality criteria: " + unknown + ". " + knownCriteria(projectId));
    }
    return resolved;
  }

  private String knownCriteria(Long projectId) {
    var known = tmsQualityStandardCriterionRepository.findAllByStandard_ProjectIdOrderBySequenceAsc(projectId).stream()
        .map(criterion -> criterion.getKey() != null ? criterion.getKey() : "id " + criterion.getId())
        .toList();
    return known.isEmpty() ? "The project has no quality standard criteria." : "Known: " + known;
  }

  private void validateNoDuplicateCriteria(List<Long> criterionIds) {
    var duplicateCriterionIds = criterionIds.stream()
        .collect(Collectors.groupingBy(id -> id, Collectors.counting()))
        .entrySet().stream()
        .filter(entry -> entry.getValue() > 1)
        .map(Map.Entry::getKey)
        .toList();
    if (!duplicateCriterionIds.isEmpty()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Duplicate criteria in qualityScores: " + duplicateCriterionIds);
    }
  }

  private void validateScoreInRange(TmsTestCaseQualityScoreRQ rq, TmsQualityStandardCriterion criterion) {
    if (rq.getScore() < 0 || rq.getScore() > criterion.getMaxPoints()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Score " + rq.getScore() + " for criterion '" + criterion.getId()
              + "' must be within [0, " + criterion.getMaxPoints() + "]");
    }
  }

  @Override
  public void applyGenerationMetadata(TmsTestCaseVersion version, TmsTestCaseGenerationMetadataRQ generation) {
    if (generation == null) {
      return;
    }
    var metadata = tmsTestCaseGenerationMetadataRepository.findByTestCaseVersionId(version.getId())
        .orElseGet(TmsTestCaseGenerationMetadata::new);
    metadata.setTestCaseVersion(version);
    metadata.setTokensIn(generation.getTokensIn());
    metadata.setTokensOut(generation.getTokensOut());
    metadata.setModel(generation.getModel());
    metadata.setSkill(generation.getSkill());
    metadata.setCostUsd(generation.getCostUsd());
    tmsTestCaseGenerationMetadataRepository.save(metadata);
  }

  @Override
  public TmsTestCaseMetricsRS buildMetrics(TmsTestCaseVersion version) {
    if (version == null) {
      return null;
    }
    return buildMetricsBatch(List.of(version)).get(version.getId());
  }

  @Override
  public Map<Long, TmsTestCaseMetricsRS> buildMetricsBatch(Collection<TmsTestCaseVersion> versions) {
    var versionsById = versions.stream()
        .filter(Objects::nonNull)
        .collect(Collectors.toMap(TmsTestCaseVersion::getId, Function.identity(), (first, second) -> first));
    if (versionsById.isEmpty()) {
      return Map.of();
    }

    var versionIds = versionsById.keySet();
    var scoresByVersionId = tmsTestCaseQualityScoreRepository.findByTestCaseVersionIdIn(versionIds).stream()
        .collect(Collectors.groupingBy(score -> score.getTestCaseVersion().getId()));
    var generationByVersionId = tmsTestCaseGenerationMetadataRepository.findByTestCaseVersionIdIn(versionIds).stream()
        .collect(Collectors.toMap(metadata -> metadata.getTestCaseVersion().getId(), Function.identity()));

    var iterationIdByVersionId = new HashMap<Long, Long>();
    var versionIdsWithoutIteration = new ArrayList<Long>();
    for (var versionId : versionIds) {
      var iterationId = iterationIdOf(versionsById.get(versionId), scoresByVersionId.getOrDefault(versionId, List.of()));
      if (iterationId != null) {
        iterationIdByVersionId.put(versionId, iterationId);
      } else if (versionsById.get(versionId).getTestCase() != null) {
        versionIdsWithoutIteration.add(versionId);
      }
    }
    addCreatingIterations(versionIdsWithoutIteration, versionsById, iterationIdByVersionId);
    Map<Long, PipelineIteration> iterationsById = iterationIdByVersionId.isEmpty() ? Map.of()
        : pipelineIterationRepository.findAllById(new HashSet<>(iterationIdByVersionId.values())).stream()
            .collect(Collectors.toMap(PipelineIteration::getId, Function.identity()));

    var result = new HashMap<Long, TmsTestCaseMetricsRS>();
    for (var versionId : versionIds) {
      var metrics = buildMetrics(versionsById.get(versionId),
          scoresByVersionId.getOrDefault(versionId, List.of()),
          generationByVersionId.get(versionId));
      if (metrics != null) {
        var iterationId = iterationIdByVersionId.get(versionId);
        var iteration = iterationId == null ? null : iterationsById.get(iterationId);
        if (iteration != null) {
          metrics.setPipelineIterationId(iteration.getId());
          metrics.setPipelineIterationNumber(iteration.getIterationNumber());
        }
        result.put(versionId, metrics);
      }
    }
    return result;
  }

  /**
   * A case is often graded before its iteration reports it, so its version names no iteration; the iteration that
   * created it is then the one whose stage lists the case (e.g. the Upload stage of Iteration #1).
   */
  private void addCreatingIterations(List<Long> versionIds, Map<Long, TmsTestCaseVersion> versionsById,
      Map<Long, Long> iterationIdByVersionId) {
    if (versionIds.isEmpty()) {
      return;
    }
    var testCaseIds = versionIds.stream().map(id -> versionsById.get(id).getTestCase().getId()).collect(Collectors.toSet());
    var iterationIdByTestCaseId = new HashMap<Long, Long>();
    stageTestCaseRepository.findCreatingIterationIdsByTestCaseIdIn(testCaseIds)
        .forEach(row -> iterationIdByTestCaseId.put(row.getTestCaseId(), row.getIterationId()));
    for (var versionId : versionIds) {
      var iterationId = iterationIdByTestCaseId.get(versionsById.get(versionId).getTestCase().getId());
      if (iterationId != null) {
        iterationIdByVersionId.put(versionId, iterationId);
      }
    }
  }

  /**
   * The iteration the scores point at, else the one that produced the version; null when neither is known.
   */
  private static Long iterationIdOf(TmsTestCaseVersion version, List<TmsTestCaseQualityScore> scores) {
    return scores.stream().map(TmsTestCaseQualityScore::getPipelineIterationId).filter(Objects::nonNull)
        .findFirst().orElse(version.getPipelineIterationId());
  }

  private TmsTestCaseMetricsRS buildMetrics(TmsTestCaseVersion version, List<TmsTestCaseQualityScore> scores,
      TmsTestCaseGenerationMetadata generation) {
    if (scores.isEmpty() && generation == null) {
      return null;
    }

    var builder = TmsTestCaseMetricsRS.builder();
    if (!scores.isEmpty()) {
      var overallScore = scores.stream().mapToInt(TmsTestCaseQualityScore::getScore).sum();
      var evaluatedAt = scores.stream().map(TmsTestCaseQualityScore::getEvaluatedAt)
          .max(Instant::compareTo).orElse(null);
      var criteria = scores.stream()
          .map(score -> TmsTestCaseMetricsRS.CriterionScore.builder()
              .criterionId(score.getCriterion().getId())
              .name(score.getCriterion().getName())
              .maxPoints(score.getCriterion().getMaxPoints())
              .score(score.getScore())
              .build())
          .collect(Collectors.toList());
      var obsolete = evaluatedAt != null && version.getUpdatedAt() != null
          && version.getUpdatedAt().isAfter(evaluatedAt);
      builder.overallScore(overallScore)
          .evaluatedAt(evaluatedAt == null ? null : evaluatedAt.toEpochMilli())
          .obsolete(obsolete)
          .criteria(criteria);
    }
    if (generation != null) {
      builder.tokensIn(generation.getTokensIn())
          .tokensOut(generation.getTokensOut())
          .model(generation.getModel())
          .skill(generation.getSkill())
          .costUsd(generation.getCostUsd());
    }
    return builder.build();
  }
}
