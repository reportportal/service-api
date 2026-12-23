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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * The rules of FORMAT.md ("Time"). Expected instants were computed with the demo kit
 * (demo-kit/demo-seed/demo_world.py, 2026-12-23): {@code day_iso(t0, n)} for day offsets and
 * {@code night_start(t0, k)} for nights, with anchorBackSeconds = 2700 and 15 nights.
 */
class DemoClockTest {

  private static final long ANCHOR_BACK = 2700;
  private static final int NIGHTS = 15;

  private static DemoClock clock(long epochSecond) {
    return new DemoClock(Instant.ofEpochSecond(epochSecond), ANCHOR_BACK, NIGHTS);
  }

  @Test
  void offsetsAreMillisecondsFromT0() {
    DemoClock clock = clock(1_800_000_000L);
    assertThat(clock.at(0)).isEqualTo(Instant.ofEpochSecond(1_800_000_000L));
    assertThat(clock.at(-348_299_001)).isEqualTo(Instant.ofEpochMilli(1_800_000_000_000L - 348_299_001));
    assertThat(clock.at(1)).isEqualTo(Instant.ofEpochMilli(1_800_000_000_001L));
  }

  @Test
  void t0IsTruncatedToWholeSeconds() {
    DemoClock clock = new DemoClock(Instant.ofEpochMilli(1_800_000_000_999L), ANCHOR_BACK, NIGHTS);
    assertThat(clock.t0()).isEqualTo(Instant.ofEpochSecond(1_800_000_000L));
    assertThat(clock.at(5)).isEqualTo(Instant.ofEpochMilli(1_800_000_000_005L));
  }

  @Test
  void offlineT0() {
    DemoClock clock = clock(1_800_000_000L); // 2027-01-15T08:00:00Z
    assertThat(clock.dayZero()).isEqualTo(Instant.parse("2027-01-15T00:00:00Z"));
    assertThat(clock.day(-45)).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    assertThat(clock.day(17)).isEqualTo(Instant.parse("2027-02-01T00:00:00Z"));
    assertThat(clock.nightStart(1)).isEqualTo(Instant.ofEpochSecond(1_798_787_700L));
    assertThat(clock.nightStart(15)).isEqualTo(Instant.ofEpochSecond(1_799_997_300L));
  }

  @Test
  void t0InsideTheAnchorWindowBelongsToThePreviousDay() {
    DemoClock clock = clock(1_799_973_899L); // 2027-01-15T00:44:59Z
    assertThat(clock.dayZero()).isEqualTo(Instant.parse("2027-01-14T00:00:00Z"));
    assertThat(clock.day(-45)).isEqualTo(Instant.parse("2026-11-30T00:00:00Z"));
    assertThat(clock.day(17)).isEqualTo(Instant.parse("2027-01-31T00:00:00Z"));
    assertThat(clock.nightStart(1)).isEqualTo(Instant.ofEpochSecond(1_798_761_599L));
    assertThat(clock.nightStart(15)).isEqualTo(Instant.ofEpochSecond(1_799_971_199L));
  }

  @Test
  void t0AtTheEndOfTheAnchorWindowBelongsToItsDay() {
    DemoClock clock = clock(1_799_973_900L); // 2027-01-15T00:45:00Z
    assertThat(clock.dayZero()).isEqualTo(Instant.parse("2027-01-15T00:00:00Z"));
    assertThat(clock.day(-45)).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    assertThat(clock.day(17)).isEqualTo(Instant.parse("2027-02-01T00:00:00Z"));
    assertThat(clock.nightStart(1)).isEqualTo(Instant.ofEpochSecond(1_798_761_600L));
    assertThat(clock.nightStart(15)).isEqualTo(Instant.ofEpochSecond(1_799_971_200L));
  }

  @Test
  void t0AtMidnight() {
    DemoClock clock = clock(1_799_971_200L); // 2027-01-15T00:00:00Z
    assertThat(clock.dayZero()).isEqualTo(Instant.parse("2027-01-14T00:00:00Z"));
    assertThat(clock.day(-45)).isEqualTo(Instant.parse("2026-11-30T00:00:00Z"));
    assertThat(clock.day(17)).isEqualTo(Instant.parse("2027-01-31T00:00:00Z"));
    assertThat(clock.nightStart(1)).isEqualTo(Instant.ofEpochSecond(1_798_758_900L));
    assertThat(clock.nightStart(15)).isEqualTo(Instant.ofEpochSecond(1_799_968_500L));
  }

  @Test
  void nightOutsideTheCalendarIsRejected() {
    assertThatThrownBy(() -> clock(1_800_000_000L).nightStart(0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> clock(1_800_000_000L).nightStart(16)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void fixtureLaunchStartsAtItsNight() {
    DemoWorldReader reader = new DemoWorldReader(new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
    DemoClock clock = DemoClock.of(Instant.ofEpochSecond(1_800_000_000L), reader.calendar());
    var pack = reader.pack("start");
    // launch files are named NNN-<stream>-N<night>-<build>.json
    for (String path : pack.launchFiles()) {
      int night = Integer.parseInt(path.replaceAll(".*-N(\\d+)-[^-]+\\.json$", "$1"));
      DemoLaunchFile launch = reader.launch(path);
      assertThat(clock.at(launch.startOffsetMs())).as(path).isEqualTo(clock.nightStart(night));
    }
  }
}
