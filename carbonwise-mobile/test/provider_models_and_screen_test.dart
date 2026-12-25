import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';
import 'package:carbonwise/models/provider_data_models.dart';
import 'package:carbonwise/providers/external_data_provider.dart';
import 'package:carbonwise/repositories/provider_repository.dart';
import 'package:carbonwise/screens/providers/grid_weather_screen.dart';
import 'package:carbonwise/services/api_service.dart';

class _FakeProviderRepo extends ProviderRepository {
  _FakeProviderRepo()
      : super(ApiService(customBaseUrl: 'https://example.invalid'));

  @override
  Future<GridObservationModel> fetchCurrentGrid({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    return GridObservationModel.fromJson({
      'region': region,
      'intensityGco2ePerKwh': null,
      'classification': 'UNAVAILABLE',
      'provider': 'NONE',
      'isLive': false,
      'stale': false,
      'status': 'unavailable',
      'limitation': 'No live grid provider configured.',
    });
  }

  @override
  Future<WeatherObservationModel> fetchCurrentWeather({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    return WeatherObservationModel.fromJson({
      'region': region,
      'temperatureC': 30.2,
      'humidityPercent': 68.0,
      'windSpeedMs': 3.5,
      'cloudCoveragePercent': 25.0,
      'weatherDescription': 'partly cloudy',
      'provider': 'OPENWEATHERMAP',
      'classification': 'MEASURED',
      'isLive': true,
      'stale': false,
      'status': 'ok',
    });
  }

  @override
  Future<RenewableSnapshotModel> fetchCurrentRenewable({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    return RenewableSnapshotModel.fromJson({
      'region': region,
      'classification': 'ESTIMATED',
      'renewablePercent': 28.5,
      'solarPercent': 12.0,
      'windPercent': 10.5,
      'hydroPercent': 6.0,
      'provider': 'ELECTRICITY_MAPS',
      'isLive': false,
      'stale': false,
      'status': 'ok',
    });
  }

  @override
  Future<List<ProviderStatusModel>> fetchProviderStatuses() async {
    return [
      ProviderStatusModel.fromJson({
        'providerKey': 'ELECTRICITY_MAPS',
        'category': 'GRID',
        'displayName': 'Electricity Maps v3',
        'enabled': false,
        'preferred': true,
        'priority': 10,
        'credentialConfigured': false,
        'credentialSource': 'NONE',
        'status': 'DISABLED',
        'consecutiveFailures': 0,
      }),
    ];
  }
}

void main() {
  test('Provider models preserve unavailable, measured, and estimated flags', () {
    final g = GridObservationModel.fromJson({
      'region': 'UNSUPPORTED',
      'intensityGco2ePerKwh': null,
      'classification': 'UNAVAILABLE',
      'provider': 'NONE',
      'status': 'unavailable',
    });
    expect(g.isUnavailable, isTrue);
    expect(g.intensityGco2ePerKwh, isNull);

    final s = ProviderStatusModel.fromJson({
      'providerKey': 'WATTTIME',
      'displayName': 'WattTime v3 MOER',
      'credentialConfigured': false,
      'credentialSource': 'NONE',
      'status': 'UNCONFIGURED',
    });
    expect(s.status, 'UNCONFIGURED');
    expect(s.credentialConfigured, isFalse);
  });

  testWidgets('GridWeatherScreen renders live, estimated, and unavailable honestly',
      (tester) async {
    final extProvider = ExternalDataProvider(_FakeProviderRepo());
    await tester.pumpWidget(
      ChangeNotifierProvider<ExternalDataProvider>.value(
        value: extProvider,
        child: const MaterialApp(home: GridWeatherScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Grid Carbon Intensity'), findsOneWidget);
    expect(find.text('UNAVAILABLE'), findsOneWidget);
    expect(find.text('30.2 °C'), findsOneWidget);
    expect(find.text('28.5%'), findsOneWidget);

    await tester.scrollUntilVisible(
      find.text('Electricity Maps v3 ★'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.text('Electricity Maps v3 ★'), findsOneWidget);
    expect(find.text('DISABLED'), findsOneWidget);
  });
}
