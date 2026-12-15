package com.epam.reportportal.base.core.tms.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchExecutionStatisticRS;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.RetentionPolicyEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.reporting.RetentionPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TmsManualLaunchMapperTest {

  @Test
  void convert_exposesRetentionPolicyAndHidesSystemAttributes() {
    var launch = new Launch();
    launch.setLaunchType(LaunchTypeEnum.MANUAL);
    launch.setRetentionPolicy(RetentionPolicyEnum.IMPORTANT);
    launch.getAttributes().add(new LaunchAttribute("retentionPolicy", "important", true));
    launch.getAttributes().add(new LaunchAttribute("team", "qa", false));

    var result = new TmsManualLaunchMapperImpl()
        .convert(launch, new TmsManualLaunchExecutionStatisticRS());

    assertEquals(RetentionPolicy.IMPORTANT, result.getRetentionPolicy());
    assertEquals(1, result.getAttributes().size());
    var attribute = result.getAttributes().iterator().next();
    assertEquals("team", attribute.getKey());
    assertEquals("qa", attribute.getValue());
    assertTrue(result.getAttributes().stream()
        .noneMatch(item -> "retentionPolicy".equals(item.getKey())));
  }

  @Test
  void convert_withoutTestPlan_returnsLaunchWithNullTestPlan() {
    var launch = new Launch();
    launch.setId(1L);
    launch.setName("Manual launch without plan");
    launch.setLaunchType(LaunchTypeEnum.MANUAL);

    var result = new TmsManualLaunchMapperImpl()
        .convert(launch, null, new User(), null);

    assertEquals(1L, result.getId());
    assertEquals("Manual launch without plan", result.getName());
    assertNull(result.getTestPlan());
    assertNull(result.getExecutionStatistic());
  }

  @Test
  void convert_marksQuickLaunchAndHidesItsSystemAttribute() {
    var quickLaunch = new Launch();
    quickLaunch.getAttributes().add(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, true));
    var mapper = new TmsManualLaunchMapperImpl();

    var quickLaunchResult = mapper.convert(quickLaunch, null);
    assertTrue(quickLaunchResult.getQuickLaunch());
    assertTrue(quickLaunchResult.getAttributes().isEmpty());
    assertTrue(mapper.convert(quickLaunch, null, new User(), null).getQuickLaunch());
    assertFalse(mapper.convert(new Launch(), null).getQuickLaunch());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void convert_withTestPlan_returnsPlanMilestoneOnlyWhenPlanHasOne(boolean hasMilestone) {
    var launch = new Launch();
    launch.setLaunchType(LaunchTypeEnum.MANUAL);
    var testPlan = new TmsTestPlan();
    testPlan.setId(5L);
    testPlan.setName("Regression plan");
    if (hasMilestone) {
      var milestone = new TmsMilestone();
      milestone.setId(7L);
      milestone.setName("Release 2.0");
      testPlan.setMilestone(milestone);
    }

    var result = new TmsManualLaunchMapperImpl().convert(launch, null, new User(), testPlan);

    assertEquals(5L, result.getTestPlan().getId());
    assertEquals("Regression plan", result.getTestPlan().getName());
    if (hasMilestone) {
      assertEquals(7L, result.getTestPlan().getMilestone().getId());
      assertEquals("Release 2.0", result.getTestPlan().getMilestone().getName());
    } else {
      assertNull(result.getTestPlan().getMilestone());
    }
  }
}
