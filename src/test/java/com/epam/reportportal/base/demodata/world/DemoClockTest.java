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
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rules of FORMAT.md ("Time"). Expected instants were computed with the demo kit
 * (demo-kit/demo-seed/demo_world.py, 2026-12-23): {@code day_iso(t0, n)} for day offsets and
 * {@code night_start(t0, k)} for nights, with anchorBackSeconds = 2700 and 15 nights; pinned TMS runs with the
 * kit's {@code LaunchSpec.start}: {@code day0(t0) + days * 86400 + hours * 3600}.
 */
class DemoClockTest {

  private static final long ANCHOR_BACK = 2700;
  private static final int NIGHTS = 15;
  private static final Pattern NIGHT = Pattern.compile("-N(\\d+)-");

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
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
    DemoClock clock = DemoClock.of(Instant.ofEpochSecond(1_800_000_000L), reader.calendar());
    var pack = reader.pack("start");
    // launch files are named NNN-<stream>-N<night>-<build>.json
    for (String path : pack.launchFiles()) {
      Matcher matcher = NIGHT.matcher(path);
      assertThat(matcher.find()).as(path).isTrue();
      int night = Integer.parseInt(matcher.group(1));
      DemoLaunchFile launch = reader.launch(path);
      assertThat(clock.at(launch.startOffsetMs())).as(path).isEqualTo(clock.nightStart(night));
    }
  }

  private static DemoTms.Run run(Long startOffsetMs, Integer startDayOffset, Double startHoursUtc) {
    return new DemoTms.Run("run:r", "r", "plan:p", "manual", "b", startOffsetMs, startDayOffset, startHoursUtc,
        List.of(), List.of(), List.of(), null);
  }

  @Test
  void runOnANightStartsAtItsOffset() {
    DemoClock clock = clock(1_800_000_000L);
    assertThat(clock.runStart(run(-81_900_000L, null, null)))
        .isEqualTo(Instant.ofEpochMilli(1_800_000_000_000L - 81_900_000L));
  }

  @Test
  void runPinnedToADayStartsAtDayZeroPlusDaysAndHours() {
    DemoClock offline = clock(1_800_000_000L);
    assertThat(offline.runStart(run(null, -18, 10d))).isEqualTo(Instant.parse("2026-12-28T10:00:00Z"));
    assertThat(offline.runStart(run(null, -18, 9.5))).isEqualTo(Instant.parse("2026-12-28T09:30:00Z"));
    assertThat(offline.runStart(run(null, 2, 0.25))).isEqualTo(Instant.parse("2027-01-17T00:15:00Z"));
    // T0 at 00:44:59: day zero is the previous day, the pinned start moves with it, not with T0's time of day
    DemoClock early = clock(1_799_973_899L);
    assertThat(early.runStart(run(null, -18, 10d))).isEqualTo(Instant.parse("2026-12-27T10:00:00Z"));
    assertThat(early.runStart(run(null, 2, 0.25))).isEqualTo(Instant.parse("2027-01-16T00:15:00Z"));
  }

  @Test
  void runNeedsExactlyOneStartForm() {
    DemoClock clock = clock(1_800_000_000L);
    assertThatThrownBy(() -> clock.runStart(run(null, null, null))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> clock.runStart(run(0L, -18, 10d))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> clock.runStart(run(null, -18, null))).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void generationClockPutsTheLatestLaunchEndOrRunStartAtNow() {
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
    Instant now = Instant.ofEpochMilli(1_800_000_000_250L);

    DemoClock launchLatest = DemoWorldGenerator.clockFor(now, reader.calendar(), List.of(-90_000L, -5_000L),
        List.of(run(-60_000L, null, null)));
    assertThat(launchLatest.at(-5_000L)).isEqualTo(Instant.ofEpochSecond(1_800_000_000L));

    DemoClock runLatest = DemoWorldGenerator.clockFor(now, reader.calendar(), List.of(-90_000L),
        List.of(run(-2_000L, null, null), run(null, -18, 10d)));
    assertThat(runLatest.runStart(run(-2_000L, null, null))).isEqualTo(Instant.ofEpochSecond(1_800_000_000L));
    assertThat(runLatest.at(-90_000L)).isEqualTo(Instant.ofEpochMilli(1_800_000_000_000L - 88_000L));

    assertThat(DemoWorldGenerator.clockFor(now, reader.calendar(), List.of(), List.of()).t0())
        .isEqualTo(Instant.ofEpochSecond(1_800_000_000L));
  }

  @Test
  void runPinnedToADayLaterThanNowMovesT0BackToThePreviousDayZero() {
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(),
        DemoWorldReader.DEFAULT_LOCATION);
    DemoTms.Run lateEvening = run(null, 0, 23d);
    // 00:35 UTC: before the 00:45 day change of a T0 at now, but the T0 of the launch end (00:50) is after it
    // 12:00 UTC: day zero is today, the run would start at 23:00 today
    for (String generatedAt : List.of("2026-12-29T00:35:00Z", "2026-12-29T12:00:00Z")) {
      Instant now = Instant.parse(generatedAt);
      DemoClock clock = DemoWorldGenerator.clockFor(now, reader.calendar(), List.of(-900_000L), List.of(lateEvening));
      assertThat(clock.t0()).as(generatedAt).isEqualTo(Instant.parse("2026-12-29T00:44:59Z"));
      assertThat(clock.runStart(lateEvening)).as(generatedAt).isEqualTo(Instant.parse("2026-12-28T23:00:00Z"));
      assertThat(clock.at(-900_000L)).as(generatedAt).isBefore(now);
      DemoClock replayed = DemoClock.of(clock.t0(), reader.calendar());
      assertThat(replayed.runStart(lateEvening)).as(generatedAt).isEqualTo(clock.runStart(lateEvening));
    }
    DemoClock onlyPinned = DemoWorldGenerator.clockFor(Instant.parse("2026-12-29T12:00:00Z"), reader.calendar(),
        List.of(), List.of(lateEvening));
    assertThat(onlyPinned.runStart(lateEvening)).isEqualTo(Instant.parse("2026-12-28T23:00:00Z"));
  }

  @Test
  void runPinnedToADayBeforeNowKeepsTheLatestLaunchEndAtNow() {
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(),
        DemoWorldReader.DEFAULT_LOCATION);
    DemoTms.Run halfPastMidnight = run(null, 0, 0.5);
    // the T0 of the launch end on both sides of the 00:45 day change, and the run before now in both cases
    for (String generatedAt : List.of("2026-12-29T00:20:00Z", "2026-12-29T00:40:00Z", "2026-12-29T00:50:00Z")) {
      Instant now = Instant.parse(generatedAt);
      DemoClock clock = DemoWorldGenerator.clockFor(now, reader.calendar(), List.of(-900_000L),
          List.of(halfPastMidnight));
      assertThat(clock.at(-900_000L)).as(generatedAt).isEqualTo(now);
      assertThat(clock.runStart(halfPastMidnight)).as(generatedAt).isBeforeOrEqualTo(now);
    }
  }

  @Test
  void shippedPacksEndNotAfterTheGenerationTime() {
    DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
    Instant now = Instant.parse("2026-12-29T12:34:56.789Z");
    for (String name : reader.packs()) {
      var pack = reader.pack(name);
      List<Long> ends = pack.launchFiles().stream().map(reader::launchEndOffsetMs).toList();
      assertThat(ends).as(name).isEqualTo(pack.launchFiles().stream().map(f -> reader.launch(f).endOffsetMs())
          .toList());
      DemoClock clock = DemoWorldGenerator.clockFor(now, reader.calendar(), ends, pack.tms().runs());
      Instant latest = ends.stream().map(clock::at).max(Instant::compareTo).orElseThrow();
      for (DemoTms.Run run : pack.tms().runs()) {
        Instant start = clock.runStart(run);
        latest = start.isAfter(latest) ? start : latest;
      }
      assertThat(latest).as(name).isBetween(now.minusSeconds(1), now);
    }
  }
}
