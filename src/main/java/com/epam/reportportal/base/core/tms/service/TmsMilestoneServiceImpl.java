package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.core.tms.mapper.TmsMilestoneMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsMilestoneRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsMilestoneFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import java.time.Instant;
import java.util.Collections;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TmsMilestoneServiceImpl implements TmsMilestoneService {

  private static final String MILESTONE_BY_ID =
      "Milestone with id: %d";

  private final TmsMilestoneMapper tmsMilestoneMapper;
  private final TmsMilestoneRepository tmsMilestoneRepository;
  private final TmsMilestoneFilterableRepository tmsMilestoneFilterableRepository;
  private final TmsTestPlanService tmsTestPlanService;
  private final TmsMilestoneAutoStatusService tmsMilestoneAutoStatusService;

  @Override
  @Transactional
  public TmsMilestoneRS create(Long projectId, TmsMilestoneCreateRQ milestoneRQ) {
    var milestone = tmsMilestoneMapper.toEntity(projectId, milestoneRQ);

    // ProductVersion is nullable and not required for now

    tmsMilestoneAutoStatusService.applyTo(milestone, Instant.now());

    var savedMilestone = tmsMilestoneRepository.save(milestone);

    // New milestone doesn't have test plans yet
    return tmsMilestoneMapper.convert(savedMilestone, Collections.emptyList());
  }

  @Override
  @Transactional(readOnly = true)
  public TmsMilestoneRS getById(Long projectId, Long milestoneId) {
    var milestone = findMilestoneByIdAndProjectId(projectId, milestoneId);
    var testPlans = tmsTestPlanService.getByMilestoneId(projectId, milestoneId);

    return tmsMilestoneMapper.convert(milestone, testPlans);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsMilestoneRS> getAll(Long projectId, Filter filter, Pageable pageable) {
    var milestoneIdsPage = tmsMilestoneFilterableRepository.findIdsByProjectIdAndFilter(projectId,
        filter, pageable);

    if (milestoneIdsPage.isEmpty()) {
      return PagedResourcesAssembler
          .<TmsMilestoneRS>pageConverter()
          .apply(new PageImpl<>(Collections.emptyList(), pageable, 0));
    }

    var milestones = tmsMilestoneRepository.findAllById(milestoneIdsPage.getContent());

    var testPlansByMilestones = tmsTestPlanService.getByMilestoneIds(
        projectId,
        milestones
            .stream()
            .map(TmsMilestone::getId)
            .collect(Collectors.toList())
    );

    // Reorder milestones according to the paged IDs
    var milestoneMap = milestones
        .stream()
        .collect(Collectors.toMap(TmsMilestone::getId, Function.identity()));

    var milestonesRS = milestoneIdsPage
        .getContent()
        .stream()
        .map(milestoneMap::get)
        .filter(Objects::nonNull)
        .map(milestone -> {
          var testPlans = testPlansByMilestones.get(milestone.getId());
          return tmsMilestoneMapper.convert(milestone, testPlans);
        })
        .toList();

    return PagedResourcesAssembler
        .<TmsMilestoneRS>pageConverter()
        .apply(new PageImpl<>(
            milestonesRS,
            pageable,
            milestoneIdsPage.getTotalElements()
        ));
  }

  @Override
  @Transactional
  public TmsMilestoneRS patch(Long projectId, Long milestoneId, TmsMilestonePatchRQ milestoneRQ) {
    var milestone = findMilestoneByIdAndProjectId(projectId, milestoneId);
    var statusBeforePatch = milestone.getStatus();

    tmsMilestoneMapper.patchEntity(projectId, milestoneRQ, milestone);

    // A manual status change always wins: the rules are not applied to this request, and the
    // options whose event has already happened are turned off so the job does not set it back.
    if (milestone.getStatus() == statusBeforePatch) {
      tmsMilestoneAutoStatusService.applyTo(milestone, Instant.now());
    } else {
      tmsMilestoneAutoStatusService.onManualStatusChange(milestone, Instant.now());
    }

    var updatedMilestone = tmsMilestoneRepository.save(milestone);

    var testPlans = tmsTestPlanService.getByMilestoneId(projectId, milestoneId);

    return tmsMilestoneMapper.convert(updatedMilestone, testPlans);
  }

  @Override
  @Transactional
  public void delete(Long projectId, Long milestoneId) {
    if (!tmsMilestoneRepository.existsByIdAndProjectId(milestoneId, projectId)) {
      throw new ReportPortalException(
          ErrorType.NOT_FOUND, MILESTONE_BY_ID.formatted(milestoneId)
      );
    }

    tmsTestPlanService.deleteTestPlansByMilestoneId(projectId, milestoneId);

    var deletedCount = tmsMilestoneRepository.deleteByIdAndProjectId(milestoneId, projectId);

    if (deletedCount == 0) {
      throw new ReportPortalException(
          ErrorType.NOT_FOUND, MILESTONE_BY_ID.formatted(milestoneId)
      );
    }
  }

  @Override
  @Transactional
  public void moveTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId,
      Long targetMilestoneId) {
    // Verify milestone exists
    if (!tmsMilestoneRepository.existsByIdAndProjectId(milestoneId, projectId)) {
      throw new ReportPortalException(ErrorType.NOT_FOUND,
          MILESTONE_BY_ID.formatted(milestoneId));
    }

    tmsTestPlanService.moveTestPlanToMilestone(projectId, milestoneId, testPlanId,
        targetMilestoneId);
  }

  @Override
  @Transactional
  public void addTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId) {
    // Verify milestone exists
    if (!tmsMilestoneRepository.existsByIdAndProjectId(milestoneId, projectId)) {
      throw new ReportPortalException(ErrorType.NOT_FOUND,
          MILESTONE_BY_ID.formatted(milestoneId));
    }

    tmsTestPlanService.addTestPlanMilestone(projectId, milestoneId, testPlanId);
  }

  @Override
  @Transactional
  public DuplicateTmsMilestoneRS duplicate(MembershipDetails membershipDetails,
      ReportPortalUser user, Long milestoneId,
      TmsMilestoneCreateRQ duplicateMilestoneRQ) {
    var projectId = membershipDetails.getProjectId();
    // Verify an original milestone exists
    var originalMilestone = findMilestoneByIdAndProjectId(projectId, milestoneId);

    // Create a new milestone with data from request
    var newMilestone = tmsMilestoneMapper.toEntity(projectId, duplicateMilestoneRQ);
    tmsMilestoneAutoStatusService.applyTo(newMilestone, Instant.now());

    var savedMilestone = tmsMilestoneRepository.save(newMilestone);

    var duplicateTestPlansRS = tmsTestPlanService.duplicateTestPlansInMilestone(
        membershipDetails, user, milestoneId, savedMilestone.getId()
    );

    return tmsMilestoneMapper.convertToDuplicateTmsMilestoneRS(
        savedMilestone, duplicateTestPlansRS
    );
  }

  /**
   * Finds a milestone by ID and project ID or throws exception.
   *
   * @param projectId   the project ID
   * @param milestoneId the milestone ID
   * @return found a milestone
   * @throws ReportPortalException if a milestone not found
   */
  private TmsMilestone findMilestoneByIdAndProjectId(Long projectId, Long milestoneId) {
    return tmsMilestoneRepository
        .findByIdAndProjectId(milestoneId, projectId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.NOT_FOUND,
            MILESTONE_BY_ID.formatted(milestoneId)));
  }
}