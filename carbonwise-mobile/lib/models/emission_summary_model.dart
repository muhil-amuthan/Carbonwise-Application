class CalculationEntry {
  static const String defaultFormula =
      'Emissions (kgCO2e) = Consumption (kWh) * Carbon intensity (gCO2e/kWh) / 1000';

  final String? consumptionId;
  final String? entryType;
  final String? periodStart;
  final String? periodEnd;
  final double consumptionKwh;
  final double? carbonIntensityGco2ePerKwh;
  final double? emissionKgCo2e;
  final String formula;
  /// MEASURED | ESTIMATED | PREDICTED | UNAVAILABLE
  final String classification;
  final String gridRegion;
  final String intensitySource;
  final String? intensityTimestamp;
  final bool matchedExactTimestamp;
  final bool isLive;
  final String? limitation;

  const CalculationEntry({
    this.consumptionId,
    this.entryType,
    this.periodStart,
    this.periodEnd,
    required this.consumptionKwh,
    this.carbonIntensityGco2ePerKwh,
    this.emissionKgCo2e,
    this.formula = defaultFormula,
    required this.classification,
    required this.gridRegion,
    required this.intensitySource,
    this.intensityTimestamp,
    this.matchedExactTimestamp = false,
    this.isLive = false,
    this.limitation,
  });

  bool get isUnavailable =>
      classification.toUpperCase() == 'UNAVAILABLE' || emissionKgCo2e == null;

  factory CalculationEntry.fromJson(Map<String, dynamic> json) {
    final rawKwh = (json['consumptionKwh'] as num?)?.toDouble();
    final rawIntensity = (json['carbonIntensityGco2ePerKwh'] as num?)?.toDouble();
    final rawEmission = (json['emissionKgCo2e'] as num?)?.toDouble();

    return CalculationEntry(
      consumptionId: json['consumptionId']?.toString(),
      entryType: json['entryType']?.toString(),
      periodStart: json['periodStart']?.toString(),
      periodEnd: json['periodEnd']?.toString(),
      consumptionKwh: (rawKwh != null && rawKwh.isFinite) ? rawKwh : 0.0,
      carbonIntensityGco2ePerKwh:
          (rawIntensity != null && rawIntensity.isFinite) ? rawIntensity : null,
      emissionKgCo2e:
          (rawEmission != null && rawEmission.isFinite) ? rawEmission : null,
      formula: json['formula']?.toString() ?? defaultFormula,
      classification: json['classification']?.toString() ?? 'UNAVAILABLE',
      gridRegion: json['gridRegion']?.toString() ?? 'UNSUPPORTED',
      intensitySource: json['intensitySource']?.toString() ?? 'NONE',
      intensityTimestamp: json['intensityTimestamp']?.toString(),
      matchedExactTimestamp: json['matchedExactTimestamp'] == true,
      isLive: json['isLive'] == true,
      limitation: json['limitation']?.toString(),
    );
  }
}

class HouseholdEmissionsSummary {
  final String householdId;
  final String householdName;
  final String gridRegion;
  final bool gridRegionSupported;
  final String? gridRegionNote;
  final double totalConsumptionKwh;
  final double calculatedConsumptionKwh;
  final double totalEmissionKgCo2e;
  final double measuredEmissionKgCo2e;
  final double estimatedEmissionKgCo2e;
  final double predictedEmissionKgCo2e;
  final int entryCount;
  final int unavailableCount;
  final String formula;
  final bool isLive;
  final String? limitation;
  final List<CalculationEntry> entries;

  const HouseholdEmissionsSummary({
    required this.householdId,
    required this.householdName,
    required this.gridRegion,
    required this.gridRegionSupported,
    this.gridRegionNote,
    required this.totalConsumptionKwh,
    required this.calculatedConsumptionKwh,
    required this.totalEmissionKgCo2e,
    required this.measuredEmissionKgCo2e,
    required this.estimatedEmissionKgCo2e,
    required this.predictedEmissionKgCo2e,
    required this.entryCount,
    required this.unavailableCount,
    required this.formula,
    required this.isLive,
    this.limitation,
    required this.entries,
  });

  factory HouseholdEmissionsSummary.fromJson(Map<String, dynamic> json) {
    final rawEntries = json['entries'];
    final parsedEntries = rawEntries is List
        ? rawEntries
            .whereType<Map>()
            .map((e) => CalculationEntry.fromJson(Map<String, dynamic>.from(e)))
            .toList()
        : <CalculationEntry>[];

    return HouseholdEmissionsSummary(
      householdId: json['householdId']?.toString() ?? '',
      householdName: json['householdName']?.toString() ?? 'Household',
      gridRegion: json['gridRegion']?.toString() ?? 'UNSUPPORTED',
      gridRegionSupported: json['gridRegionSupported'] == true,
      gridRegionNote: json['gridRegionNote']?.toString(),
      totalConsumptionKwh:
          (json['totalConsumptionKwh'] as num?)?.toDouble() ?? 0.0,
      calculatedConsumptionKwh:
          (json['calculatedConsumptionKwh'] as num?)?.toDouble() ?? 0.0,
      totalEmissionKgCo2e:
          (json['totalEmissionKgCo2e'] as num?)?.toDouble() ?? 0.0,
      measuredEmissionKgCo2e:
          (json['measuredEmissionKgCo2e'] as num?)?.toDouble() ?? 0.0,
      estimatedEmissionKgCo2e:
          (json['estimatedEmissionKgCo2e'] as num?)?.toDouble() ?? 0.0,
      predictedEmissionKgCo2e:
          (json['predictedEmissionKgCo2e'] as num?)?.toDouble() ?? 0.0,
      entryCount: (json['entryCount'] as num?)?.toInt() ?? 0,
      unavailableCount: (json['unavailableCount'] as num?)?.toInt() ?? 0,
      formula: json['formula']?.toString() ?? CalculationEntry.defaultFormula,
      isLive: json['isLive'] == true,
      limitation: json['limitation']?.toString(),
      entries: parsedEntries,
    );
  }
}

class GridRegionInfo {
  final String code;
  final String label;
  final bool supported;
  final String dataSource;
  final bool isLive;
  final String note;

  const GridRegionInfo({
    required this.code,
    required this.label,
    required this.supported,
    required this.dataSource,
    required this.isLive,
    required this.note,
  });

  factory GridRegionInfo.fromJson(Map<String, dynamic> json) {
    return GridRegionInfo(
      code: json['code']?.toString() ?? 'UNSUPPORTED',
      label: json['label']?.toString() ?? 'Unsupported region',
      supported: json['supported'] == true,
      dataSource: json['dataSource']?.toString() ?? 'NONE',
      isLive: json['isLive'] == true,
      note: json['note']?.toString() ?? '',
    );
  }
}
