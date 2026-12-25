import 'emission_summary_model.dart';

class ElectricityConsumption {
  final String id;
  final String householdId;
  final String? userId;
  final String entryType; // DAILY | MONTHLY
  final double consumptionKwh;
  final double? meterReading;
  final double? previousMeterReading;
  final String periodStart;
  final String periodEnd;
  final String readingSource; // MANUAL | SMART_METER
  final String? meterId;
  final String? notes;
  final String? createdAt;
  final CalculationEntry? emission;

  const ElectricityConsumption({
    required this.id,
    required this.householdId,
    this.userId,
    required this.entryType,
    required this.consumptionKwh,
    this.meterReading,
    this.previousMeterReading,
    required this.periodStart,
    required this.periodEnd,
    this.readingSource = 'MANUAL',
    this.meterId,
    this.notes,
    this.createdAt,
    this.emission,
  });

  factory ElectricityConsumption.fromJson(Map<String, dynamic> json) {
    final id = json['id']?.toString();
    final householdId = json['householdId']?.toString();
    if (id == null || id.isEmpty) {
      throw const FormatException('Electricity reading response missing id');
    }
    if (householdId == null || householdId.isEmpty) {
      throw const FormatException('Electricity reading missing householdId');
    }
    final rawKwh = (json['consumptionKwh'] as num?)?.toDouble();
    if (rawKwh == null || !rawKwh.isFinite) {
      throw const FormatException('Electricity reading missing consumptionKwh');
    }

    final rawEmission = json['emission'];
    return ElectricityConsumption(
      id: id,
      householdId: householdId,
      userId: json['userId']?.toString(),
      entryType: json['entryType']?.toString() ?? 'MONTHLY',
      consumptionKwh: rawKwh,
      meterReading: (json['meterReading'] as num?)?.toDouble(),
      previousMeterReading: (json['previousMeterReading'] as num?)?.toDouble(),
      periodStart: json['periodStart']?.toString() ?? '',
      periodEnd: json['periodEnd']?.toString() ?? '',
      readingSource: json['readingSource']?.toString() ?? 'MANUAL',
      meterId: json['meterId']?.toString(),
      notes: json['notes']?.toString(),
      createdAt: json['createdAt']?.toString(),
      emission: rawEmission is Map
          ? CalculationEntry.fromJson(Map<String, dynamic>.from(rawEmission))
          : null,
    );
  }
}
