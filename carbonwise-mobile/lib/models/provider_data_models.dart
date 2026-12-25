class GridObservationModel {
  final String region;
  final String? zone;
  final double? intensityGco2ePerKwh;
  final double? solarWindPercent;
  final double? hydroPercent;
  final double? gasPercent;
  final double? coalPercent;
  final String classification; // MEASURED | ESTIMATED | PREDICTED | UNAVAILABLE
  final String provider;
  final String? observedAt;
  final bool isLive;
  final bool stale;
  final String? sourceNote;
  final String? limitation;
  final String status;

  const GridObservationModel({
    required this.region,
    this.zone,
    this.intensityGco2ePerKwh,
    this.solarWindPercent,
    this.hydroPercent,
    this.gasPercent,
    this.coalPercent,
    required this.classification,
    required this.provider,
    this.observedAt,
    required this.isLive,
    required this.stale,
    this.sourceNote,
    this.limitation,
    required this.status,
  });

  bool get isUnavailable =>
      status.toLowerCase() == 'unavailable' ||
      classification.toUpperCase() == 'UNAVAILABLE' ||
      intensityGco2ePerKwh == null;

  factory GridObservationModel.fromJson(Map<String, dynamic> json) {
    return GridObservationModel(
      region: json['region']?.toString() ?? 'IN_NATIONAL_GRID_PROXY',
      zone: json['zone']?.toString(),
      intensityGco2ePerKwh: (json['intensityGco2ePerKwh'] as num?)?.toDouble(),
      solarWindPercent: (json['solarWindPercent'] as num?)?.toDouble(),
      hydroPercent: (json['hydroPercent'] as num?)?.toDouble(),
      gasPercent: (json['gasPercent'] as num?)?.toDouble(),
      coalPercent: (json['coalPercent'] as num?)?.toDouble(),
      classification: json['classification']?.toString() ?? 'UNAVAILABLE',
      provider: json['provider']?.toString() ?? 'NONE',
      observedAt: json['observedAt']?.toString(),
      isLive: json['isLive'] == true,
      stale: json['stale'] == true,
      sourceNote: json['sourceNote']?.toString(),
      limitation: json['limitation']?.toString(),
      status: json['status']?.toString() ?? 'unavailable',
    );
  }
}

class WeatherObservationModel {
  final String region;
  final double? temperatureC;
  final double? humidityPercent;
  final double? windSpeedMs;
  final double? cloudCoveragePercent;
  final String? weatherCondition;
  final String? weatherDescription;
  final String? observedAt;
  final String provider;
  final String classification;
  final bool isLive;
  final bool stale;
  final String? limitation;
  final String status;

  const WeatherObservationModel({
    required this.region,
    this.temperatureC,
    this.humidityPercent,
    this.windSpeedMs,
    this.cloudCoveragePercent,
    this.weatherCondition,
    this.weatherDescription,
    this.observedAt,
    required this.provider,
    required this.classification,
    required this.isLive,
    required this.stale,
    this.limitation,
    required this.status,
  });

  bool get isUnavailable =>
      status.toLowerCase() == 'unavailable' ||
      classification.toUpperCase() == 'UNAVAILABLE' ||
      temperatureC == null;

  factory WeatherObservationModel.fromJson(Map<String, dynamic> json) {
    return WeatherObservationModel(
      region: json['region']?.toString() ?? 'IN_NATIONAL_GRID_PROXY',
      temperatureC: (json['temperatureC'] as num?)?.toDouble(),
      humidityPercent: (json['humidityPercent'] as num?)?.toDouble(),
      windSpeedMs: (json['windSpeedMs'] as num?)?.toDouble(),
      cloudCoveragePercent: (json['cloudCoveragePercent'] as num?)?.toDouble(),
      weatherCondition: json['weatherCondition']?.toString(),
      weatherDescription: json['weatherDescription']?.toString(),
      observedAt: json['observedAt']?.toString(),
      provider: json['provider']?.toString() ?? 'NONE',
      classification: json['classification']?.toString() ?? 'UNAVAILABLE',
      isLive: json['isLive'] == true,
      stale: json['stale'] == true,
      limitation: json['limitation']?.toString(),
      status: json['status']?.toString() ?? 'unavailable',
    );
  }
}

class RenewableSnapshotModel {
  final String region;
  final String classification;
  final double? renewablePercent;
  final double? fossilFreePercent;
  final double? solarPercent;
  final double? windPercent;
  final double? hydroPercent;
  final double? totalMw;
  final String provider;
  final String? observedAt;
  final bool isLive;
  final bool stale;
  final String? sourceNote;
  final String? limitation;
  final String status;

  const RenewableSnapshotModel({
    required this.region,
    required this.classification,
    this.renewablePercent,
    this.fossilFreePercent,
    this.solarPercent,
    this.windPercent,
    this.hydroPercent,
    this.totalMw,
    required this.provider,
    this.observedAt,
    required this.isLive,
    required this.stale,
    this.sourceNote,
    this.limitation,
    required this.status,
  });

  bool get isUnavailable =>
      status.toLowerCase() == 'unavailable' ||
      classification.toUpperCase() == 'UNAVAILABLE';

  factory RenewableSnapshotModel.fromJson(Map<String, dynamic> json) {
    return RenewableSnapshotModel(
      region: json['region']?.toString() ?? 'IN_NATIONAL_GRID_PROXY',
      classification: json['classification']?.toString() ?? 'UNAVAILABLE',
      renewablePercent: (json['renewablePercent'] as num?)?.toDouble(),
      fossilFreePercent: (json['fossilFreePercent'] as num?)?.toDouble(),
      solarPercent: (json['solarPercent'] as num?)?.toDouble(),
      windPercent: (json['windPercent'] as num?)?.toDouble(),
      hydroPercent: (json['hydroPercent'] as num?)?.toDouble(),
      totalMw: (json['totalMw'] as num?)?.toDouble(),
      provider: json['provider']?.toString() ?? 'NONE',
      observedAt: json['observedAt']?.toString(),
      isLive: json['isLive'] == true,
      stale: json['stale'] == true,
      sourceNote: json['sourceNote']?.toString(),
      limitation: json['limitation']?.toString(),
      status: json['status']?.toString() ?? 'unavailable',
    );
  }
}

class ProviderStatusModel {
  final String providerKey;
  final String category;
  final String displayName;
  final bool enabled;
  final bool preferred;
  final int priority;
  final bool credentialConfigured;
  final String credentialSource;
  final String status;
  final String? lastSuccessAt;
  final String? lastErrorMessage;
  final int consecutiveFailures;

  const ProviderStatusModel({
    required this.providerKey,
    required this.category,
    required this.displayName,
    required this.enabled,
    required this.preferred,
    required this.priority,
    required this.credentialConfigured,
    required this.credentialSource,
    required this.status,
    this.lastSuccessAt,
    this.lastErrorMessage,
    required this.consecutiveFailures,
  });

  factory ProviderStatusModel.fromJson(Map<String, dynamic> json) {
    return ProviderStatusModel(
      providerKey: json['providerKey']?.toString() ?? '',
      category: json['category']?.toString() ?? '',
      displayName: json['displayName']?.toString() ?? '',
      enabled: json['enabled'] == true,
      preferred: json['preferred'] == true,
      priority: (json['priority'] as num?)?.toInt() ?? 100,
      credentialConfigured: json['credentialConfigured'] == true,
      credentialSource: json['credentialSource']?.toString() ?? 'NONE',
      status: json['status']?.toString() ?? 'DISABLED',
      lastSuccessAt: json['lastSuccessAt']?.toString(),
      lastErrorMessage: json['lastErrorMessage']?.toString(),
      consecutiveFailures: (json['consecutiveFailures'] as num?)?.toInt() ?? 0,
    );
  }
}
