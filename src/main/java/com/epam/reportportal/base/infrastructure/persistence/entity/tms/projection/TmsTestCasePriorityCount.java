package com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection;

/**
 * Projection for test case counts by priority.
 */
public interface TmsTestCasePriorityCount {

  /**
   * Returns the priority in upper case.
   *
   * @return the priority
   */
  String getPriority();

  /**
   * Returns the number of test cases of the priority.
   *
   * @return the count
   */
  Long getCount();
}
