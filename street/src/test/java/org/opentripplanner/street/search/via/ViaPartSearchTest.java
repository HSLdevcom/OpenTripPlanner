package org.opentripplanner.street.search.via;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.opentripplanner.street.model.StreetModelFactory.intersectionVertex;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opentripplanner.service.vehiclerental.GeofencingZoneService;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.api.search.StreetVia;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.street.service.StreetLimitationParametersService;

class ViaPartSearchTest {

  private final ViaPartSearch subject = new ViaPartSearch(
    StreetLimitationParametersService.DEFAULT,
    GeofencingZoneService.EMPTY,
    () -> {}
  );

  @ParameterizedTest
  @CsvSource({
    "WALK, WALK",
    "BIKE, BIKE",
    "CAR, CAR",
    "BIKE_TO_PARK, WALK",
    "CAR_TO_PARK, WALK",
    "BIKE_RENTAL, WALK",
    "SCOOTER_RENTAL, WALK",
    "CAR_RENTAL, WALK",
    "CAR_PICKUP, WALK",
    "CAR_HAILING, WALK",
    "TAXI, WALK",
  })
  void modeAfterFirstVia(StreetMode mode, StreetMode expected) {
    assertEquals(expected, ViaPartSearch.modeAfterFirstVia(mode));
  }

  @ParameterizedTest
  @CsvSource({ "WALK, 1.5", "BIKE, 5", "BIKE_RENTAL, 5", "SCOOTER_RENTAL, 7" })
  void maxSpeedIsTheSpeedOfTheMode(StreetMode mode, double expectedSpeed) {
    assertEquals(expectedSpeed, subject.maxSpeed(speedRequest(mode), mode));
  }

  @Test
  void maxSpeedForDrivingIsTheMaxCarSpeed() {
    var maxCarSpeed = StreetLimitationParametersService.DEFAULT.maxCarSpeed();

    assertEquals(
      maxCarSpeed,
      subject.maxSpeed(speedRequest(StreetMode.CAR_TO_PARK), StreetMode.CAR_TO_PARK),
      1e-6
    );
  }

  @Test
  void closenessEnvelopeCoversAllTheVertices() {
    var first = intersectionVertex("envelopeFirst", 59.9, 10.7);
    var second = intersectionVertex("envelopeSecond", 59.95, 10.8);

    var envelope = ViaPartSearch.closenessEnvelope(Set.of(first, second));

    assertThat(envelope.contains(first.getCoordinate())).isTrue();
    assertThat(envelope.contains(second.getCoordinate())).isTrue();
  }

  @Test
  void chainNeedsAnOriginOrADestination() {
    var vias = List.of(
      new StreetVia(Set.of(intersectionVertex("via1", 59.9, 10.7)), Duration.ZERO),
      new StreetVia(Set.of(intersectionVertex("via2", 59.95, 10.7)), Duration.ZERO)
    );

    assertThrows(IllegalArgumentException.class, () ->
      subject.chain(StreetSearchRequest.of().build(), null, vias, null, Duration.ofHours(1))
    );
  }

  private static StreetSearchRequest speedRequest(StreetMode mode) {
    return StreetSearchRequest.of()
      .withMode(mode)
      .withWalk(w -> w.withSpeed(1.5))
      .withBike(b -> b.withSpeed(5))
      .withScooter(s -> s.withSpeed(7))
      .build();
  }
}
