import 'package:flutter_test/flutter_test.dart';
import 'package:carbonwise/models/prediction_model.dart';
import 'package:carbonwise/models/device_model.dart';
import 'package:carbonwise/models/carbon_intensity_model.dart';

void main() {
  test('Prediction.fromJson parses Flask 24h blend payload accurately', () {
    final pred = Prediction.fromJson({
      'id': 'pred_24h_2026-12-20T10:00:00',
      'predictedAt': '2026-12-20T10:00:00',
      'referenceTimestamp': '2026-12-18T22:00:00',
      'dataSource': 'historical_dataset',
      'isLive': false,
      'gridScope': 'IN_NATIONAL_GRID_PROXY',
      'modelType': 'RandomForestRegressor',
      'directHorizonsUsed': [6, 12, 24],
      'dataPoints': [
        {
          'time': '2026-12-19T22:00:00',
          'predictedIntensity': 709.82,
          'horizonHours': 24,
          'forecastStrategy': 'direct_persistence_blend',
          'predictionStd': 10.45,
        }
      ],
      'bestChargingTime': '10:00 - 14:00',
      'bestApplianceTime': '11:00 - 13:00',
      'recommendation': 'Best 4h EV charging window: 10:00 - 14:00',
      'baselineIntensity': 640.0,
      'estimatedCarbonSavingPercent': 12.5,
    });

    expect(pred.isLive, false);
    expect(pred.gridScope, 'IN_NATIONAL_GRID_PROXY');
    expect(pred.dataPoints.length, 1);
    expect(pred.dataPoints.first.predictionStd, 10.45);
    expect(pred.dataPoints.first.forecastStrategy, 'direct_persistence_blend');
    expect(pred.dataPoints.first.confidence, isNull);
  });

  test('Prediction.fromJson does not fabricate windows when fields are absent', () {
    final pred = Prediction.fromJson({});
    expect(pred.bestChargingTime, 'Not available');
    expect(pred.bestApplianceTime, 'Not available');
    expect(pred.dataPoints, isEmpty);
    expect(pred.isLive, false);
  });

  test('Device.fromJson handles missing createdAt from backend DTO', () {
    final device = Device.fromJson({
      'id': 'd-1',
      'userId': 'u-1',
      'name': 'EV Charger',
      'type': 'EV_CHARGER',
      'powerRating': 7.4,
      'isActive': true,
      'isScheduled': false,
    });
    expect(device.id, 'd-1');
    expect(device.isActive, true);
    expect(device.powerRating, 7.4);
  });

  test('CarbonIntensity.fromJson rejects missing intensity', () {
    expect(
      () => CarbonIntensity.fromJson({'status': 'unavailable'}),
      throwsFormatException,
    );
  });
}
