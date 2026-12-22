package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.model.Page;
import org.springframework.data.domain.Pageable;

/**
 * Service interface for managing milestones in the TMS module.
 */
public interface TmsMilestoneService {

  /**
   * Creates a new milestone.
   *
   * @param projectId  the project ID
   * @param milestoneRQ the milestone request data
   * @return created milestone details
   */
  TmsMilestoneRS create(Long projectId, TmsMilestoneCreateRQ milestoneRQ);

  /**
   * Retrieves a milestone by its ID.
   *
   * @param projectId   the project ID
   * @param milestoneId the milestone ID
   * @return milestone details
   */
  TmsMilestoneRS getById(Long projectId, Long milestoneId);

  /**
   * Retrieves milestones by criteria with pagination.
   *
   * @param projectId     the project ID
   * @param filter        the filter
   * @param pageable      pagination details
   * @return paginated list of milestones
   */
  Page<TmsMilestoneRS> getAll(Long projectId, Filter filter, Pageable pageable);

  /**
   * Applies partial updates to an existing milestone.
   *
   * @param projectId   the project ID
   * @param milestoneId the milestone ID
   * @param milestoneRQ the milestone patch data
   * @return updated milestone details
   */
  TmsMilestoneRS patch(Long projectId, Long milestoneId, TmsMilestonePatchRQ milestoneRQ);

  /**
   * Deletes a milestone by its ID.
   *
   * @param projectId   the project ID
   * @param milestoneId the milestone ID
   */
  void delete(Long projectId, Long milestoneId);

  /**
   * Unlinks a test plan from its milestone by moving it to the target milestone, so the test plan
   * is never left without a milestone.
   *
   * @param projectId         the project ID
   * @param milestoneId       the ID of the milestone the test plan is in
   * @param testPlanId        the test plan ID to move
   * @param targetMilestoneId the ID of the milestone to move the test plan to
   */
  void moveTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId,
      Long targetMilestoneId);

  /**
   * Added a test plan to a milestone.
   *
   * @param projectId   the project ID
   * @param milestoneId the milestone ID
   * @param testPlanId  the test plan ID to add
   */
  void addTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId);

  /**
   * Duplicates an existing milestone.
   *
   * @param membershipDetails    the membership details of user
   * @param user                 the authenticated user
   * @param milestoneId          the milestone ID to duplicate
   * @param duplicateMilestoneRQ the duplicate milestone request data
   * @return duplicated milestone details
   */
  DuplicateTmsMilestoneRS duplicate(MembershipDetails membershipDetails, ReportPortalUser user,
      Long milestoneId, TmsMilestoneCreateRQ duplicateMilestoneRQ);
}
