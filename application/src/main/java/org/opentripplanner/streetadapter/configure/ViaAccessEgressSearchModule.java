package org.opentripplanner.streetadapter.configure;

import dagger.Module;
import dagger.Provides;
import jakarta.inject.Singleton;
import org.opentripplanner.framework.application.OTPRequestTimeoutException;
import org.opentripplanner.service.vehiclerental.VehicleRentalService;
import org.opentripplanner.street.api.search.ViaAccessEgressSearch;
import org.opentripplanner.street.search.via.DefaultViaAccessEgressSearch;
import org.opentripplanner.street.service.StreetLimitationParametersService;

/**
 * Provides the one {@link ViaAccessEgressSearch}, shared by all requests. Before each street
 * search, it checks that the HTTP request has not timed out.
 */
@Module
public abstract class ViaAccessEgressSearchModule {

  @Provides
  @Singleton
  public static ViaAccessEgressSearch viaAccessEgressSearch(
    StreetLimitationParametersService streetLimitationParametersService,
    VehicleRentalService vehicleRentalService
  ) {
    return new DefaultViaAccessEgressSearch(
      streetLimitationParametersService,
      vehicleRentalService,
      OTPRequestTimeoutException::checkForTimeout
    );
  }
}
