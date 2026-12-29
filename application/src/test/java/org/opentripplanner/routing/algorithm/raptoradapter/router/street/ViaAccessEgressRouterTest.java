package org.opentripplanner.routing.algorithm.raptoradapter.router.street;

import static com.google.common.truth.Truth.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opentripplanner.core.model.id.FeedScopedId;
import org.opentripplanner.model.GenericLocation;
import org.opentripplanner.place.api.ViaNearbyStop;
import org.opentripplanner.routing.algorithm.GraphRoutingTest;
import org.opentripplanner.routing.algorithm.raptoradapter.transit.mappers.AccessEgressMapper;
import org.opentripplanner.routing.api.request.RouteRequest;
import org.opentripplanner.routing.api.request.via.PassThroughViaLocation;
import org.opentripplanner.routing.api.request.via.ViaLocation;
import org.opentripplanner.routing.api.request.via.VisitViaLocation;
import org.opentripplanner.routing.linking.LinkingContextFactory;
import org.opentripplanner.routing.linking.VertexLinkerTestFactory;
import org.opentripplanner.routing.linking.internal.VertexCreationService;
import org.opentripplanner.routing.linking.mapping.LinkingContextRequestMapper;
import org.opentripplanner.standalone.api.TestServerContext;
import org.opentripplanner.street.geometry.WgsCoordinate;
import org.opentripplanner.street.graph.Graph;
import org.opentripplanner.street.linking.TemporaryVerticesContainer;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.transit.repository.DefaultTimetableRepository;
import org.opentripplanner.transit.service.DefaultTransitService;
import org.opentripplanner.transit.service.TransitService;
import org.opentripplanner.transit.service.TransitServiceResolver;

/**
 * The street network is a line: ORIGIN -- VIA -- STOP -- FAR_AWAY.
 */
class ViaAccessEgressRouterTest extends GraphRoutingTest {

  private static final WgsCoordinate ORIGIN = new WgsCoordinate(60.0, 25.0);
  private static final WgsCoordinate VIA = ORIGIN.moveEastMeters(500);
  private static final WgsCoordinate STOP = ORIGIN.moveEastMeters(600);
  private static final WgsCoordinate FAR_AWAY = ORIGIN.moveEastMeters(100_000);
  private static final FeedScopedId STOP_ID = new FeedScopedId("F", "S");

  private static final VisitViaLocation COORDINATE_A = coordinateVia("A");
  private static final VisitViaLocation COORDINATE_B = coordinateVia("B");
  private static final VisitViaLocation COORDINATE_C = coordinateVia("C");
  private static final VisitViaLocation STOP_ONLY = new VisitViaLocation(
    "stop",
    Duration.ZERO,
    List.of(STOP_ID),
    null
  );
  private static final PassThroughViaLocation PASS_THROUGH = new PassThroughViaLocation(
    "passThrough",
    List.of(STOP_ID)
  );

  private Graph graph;
  private TransitService transitService;

  @BeforeEach
  protected void setUp() throws Exception {
    var otpModel = modelOf(
      new GraphRoutingTest.Builder() {
        @Override
        public void build() {
          var origin = intersection("Origin", ORIGIN);
          var via = intersection("Via", VIA);
          var stopStreet = intersection("StopStreet", STOP);
          var farAway = intersection("FarAway", FAR_AWAY);
          biStreet(origin, via, 500);
          biStreet(via, stopStreet, 100);
          biStreet(stopStreet, farAway, 1_000_000);
          biLink(stopStreet, stop("S", STOP));
        }
      }
    );
    graph = otpModel.graph();
    transitService = new DefaultTransitService(
      otpModel.transitRepository(),
      DefaultTimetableRepository.scheduledOnly(
        otpModel.timetableDataImport().toScheduledTimetableData()
      )
    );
  }

  @Test
  void accessVisitsTheViaLocationsAtTheStart() {
    var vias = List.<ViaLocation>of(COORDINATE_A, COORDINATE_B, STOP_ONLY, COORDINATE_C);

    assertThat(ViaAccessEgressRouter.visitableVias(vias, AccessEgressType.ACCESS))
      .containsExactly(COORDINATE_A, COORDINATE_B)
      .inOrder();
  }

  @Test
  void egressVisitsTheViaLocationsAtTheEnd() {
    var vias = List.<ViaLocation>of(COORDINATE_A, PASS_THROUGH, COORDINATE_B, COORDINATE_C);

    assertThat(ViaAccessEgressRouter.visitableVias(vias, AccessEgressType.EGRESS))
      .containsExactly(COORDINATE_B, COORDINATE_C)
      .inOrder();
  }

  @Test
  void viaLocationsVisitedByTransitFirstAreNotVisited() {
    var vias = List.<ViaLocation>of(PASS_THROUGH, COORDINATE_A);

    assertThat(ViaAccessEgressRouter.visitableVias(vias, AccessEgressType.ACCESS)).isEmpty();
  }

  @Test
  void accessToTheStopThroughTheVia() {
    var stops = find(location(ORIGIN), location(FAR_AWAY), AccessEgressType.ACCESS);

    assertThat(viaCounts(stops)).containsExactly(1);
  }

  @Test
  void egressFromTheStopThroughTheVia() {
    var stops = find(location(FAR_AWAY), location(ORIGIN), AccessEgressType.EGRESS);

    assertThat(viaCounts(stops)).containsExactly(1);
  }

  private List<Integer> viaCounts(List<ViaNearbyStop> stops) {
    var mapper = new AccessEgressMapper(new TransitServiceResolver(transitService));
    return mapper
      .mapNearbyStops(List.copyOf(stops))
      .stream()
      .map(it -> it.numberOfViaLocationsVisited())
      .toList();
  }

  private List<ViaNearbyStop> find(
    GenericLocation from,
    GenericLocation to,
    AccessEgressType accessOrEgress
  ) {
    var request = RouteRequest.of()
      .withFrom(from)
      .withTo(to)
      .withViaLocations(List.of(new VisitViaLocation("via", Duration.ZERO, List.of(), VIA)))
      .buildRequest();

    try (var verticesContainer = new TemporaryVerticesContainer()) {
      var linkingContextFactory = new LinkingContextFactory(
        graph,
        new VertexCreationService(VertexLinkerTestFactory.of(graph)),
        new TransitServiceResolver(transitService)
      );
      var linkingContext = linkingContextFactory.create(
        verticesContainer,
        LinkingContextRequestMapper.map(request)
      );

      return ViaAccessEgressRouter.findAccessEgresses(
        TestServerContext.createViaAccessEgressSearch(),
        request,
        StreetMode.WALK,
        List.of(),
        accessOrEgress,
        Duration.ofMinutes(30),
        10,
        linkingContext
      );
    }
  }

  private static GenericLocation location(WgsCoordinate coordinate) {
    return GenericLocation.fromCoordinate(coordinate.latitude(), coordinate.longitude());
  }

  private static VisitViaLocation coordinateVia(String label) {
    return new VisitViaLocation(label, Duration.ZERO, List.of(), VIA);
  }
}
