package com.epam.reportportal.base.infrastructure.persistence.entity.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import java.util.Objects;

/**
 * The Quick launch of a test plan: one shared manual launch per test plan, created by the first
 * Quick Run of a test case from the test plan. It is a manual launch linked to the test plan and
 * marked with a system launch attribute {@value #ATTRIBUTE_KEY}. System attributes are not shown
 * in the API responses and are kept by the attribute updates of the launch.
 */
public final class TmsQuickLaunch {

  /**
   * Key of the system launch attribute that marks a Quick launch.
   */
  public static final String ATTRIBUTE_KEY = "quickLaunch";

  /**
   * Value of the system launch attribute that marks a Quick launch.
   */
  public static final String ATTRIBUTE_VALUE = "true";

  /**
   * Prefix of the Quick launch name, followed by the test plan name.
   */
  public static final String NAME_PREFIX = "Quick launch for ";

  private TmsQuickLaunch() {
  }

  /**
   * Checks whether the launch is a Quick launch.
   *
   * @param launch launch, may be null
   * @return true if the launch has the Quick launch system attribute
   */
  public static boolean isQuickLaunch(Launch launch) {
    return launch != null && launch.getAttributes() != null && launch.getAttributes().stream()
        .anyMatch(attribute -> Boolean.TRUE.equals(attribute.isSystem())
            && ATTRIBUTE_KEY.equals(attribute.getKey()));
  }

  /**
   * Builds the Quick launch name, cut to the maximum launch name length.
   *
   * @param testPlanName test plan name, may be null
   * @param maxLength    maximum length of a launch name
   * @return launch name
   */
  public static String buildName(String testPlanName, int maxLength) {
    var name = NAME_PREFIX + Objects.toString(testPlanName, "");
    return name.length() > maxLength ? name.substring(0, maxLength) : name;
  }
}
