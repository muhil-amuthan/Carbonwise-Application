class Prediction {
  final String id;
  final DateTime predictedAt;
  final DateTime? referenceTimestamp;
  final String? dataSource;
  final bool isLive;
  final String? gridScope;
  final bool? weatherAssumedConstant;
  final String? modelType;
  final List<int> directHorizonsUsed;
  final List<PredictionDataPoint> dataPoints;
  final String bestChargingTime;
  final String bestApplianceTime;
  final String recommendation;
  final String? recommendationStatus;
  final double? baselineIntensity;
  final String? baselineMethod;
  final double? estimatedCarbonSavingPercent;

  Prediction({
    required this.id,
    required this.predictedAt,
    this.referenceTimestamp,
    this.dataSource,
    this.isLive = false,
    this.gridScope,
    this.weatherAssumedConstant,
    this.modelType,
    this.directHorizonsUsed = const [],
    required this.dataPoints,
    required this.bestChargingTime,
    required this.bestApplianceTime,
    required this.recommendation,
    this.recommendationStatus,
    this.baselineIntensity,
    this.baselineMethod,
    this.estimatedCarbonSavingPercent,
  });

  factory Prediction.fromJson(Map<String, dynamic> json) {
    final rawPoints = json['dataPoints'] ?? json['data_points'];
    return Prediction(
      id: json['id']?.toString() ?? '',
      predictedAt: json['predictedAt'] != null
          ? (DateTime.tryParse(json['predictedAt'].toString()) ?? DateTime.now())
          : DateTime.now(),
      referenceTimestamp: json['referenceTimestamp'] != null
          ? DateTime.tryParse(json['referenceTimestamp'].toString())
          : null,
      dataSource: json['dataSource']?.toString(),
      isLive: json['isLive'] == true,
      gridScope: json['gridScope']?.toString(),
      weatherAssumedConstant: json['weatherAssumedConstant'] is bool
          ? json['weatherAssumedConstant'] as bool
          : null,
      modelType: json['modelType']?.toString(),
      directHorizonsUsed: (json['directHorizonsUsed'] as List?)
              ?.whereType<num>()
              .map((e) => e.toInt())
              .toList() ??
          const [],
      dataPoints: (rawPoints as List?)
              ?.whereType<Map>()
              .map((e) => PredictionDataPoint.fromJson(Map<String, dynamic>.from(e)))
              .toList() ??
          const [],
      bestChargingTime: json['bestChargingTime']?.toString() ?? 'Not available',
      bestApplianceTime: json['bestApplianceTime']?.toString() ?? 'Not available',
      recommendation: json['recommendation']?.toString() ?? 'Recommendation unavailable.',
      recommendationStatus: json['recommendationStatus']?.toString(),
      baselineIntensity: (json['baselineIntensity'] as num?)?.toDouble(),
      baselineMethod: json['baselineMethod']?.toString(),
      estimatedCarbonSavingPercent:
          (json['estimatedCarbonSavingPercent'] as num?)?.toDouble(),
    );
  }
}

class PredictionDataPoint {
  final DateTime time;
  final double predictedIntensity;
  final int? horizonHours;
  final bool? isRecursive;
  final String? forecastStrategy;
  final String? modelArtifact;
  final String? weatherSource;
  final double? predictionStd;
  final double? directModelPrediction;
  final double? persistencePrediction;
  final double? blendedPrediction;
  final double? confidence;

  PredictionDataPoint({
    required this.time,
    required this.predictedIntensity,
    this.horizonHours,
    this.isRecursive,
    this.forecastStrategy,
    this.modelArtifact,
    this.weatherSource,
    this.predictionStd,
    this.directModelPrediction,
    this.persistencePrediction,
    this.blendedPrediction,
    this.confidence,
  });

  factory PredictionDataPoint.fromJson(Map<String, dynamic> json) {
    return PredictionDataPoint(
      time: json['time'] != null
          ? (DateTime.tryParse(json['time'].toString()) ?? DateTime.now())
          : DateTime.now(),
      predictedIntensity: (json['predictedIntensity'] as num?)?.toDouble() ?? 0.0,
      horizonHours: (json['horizonHours'] as num?)?.toInt(),
      isRecursive: json['isRecursive'] is bool ? json['isRecursive'] as bool : null,
      forecastStrategy: json['forecastStrategy']?.toString(),
      modelArtifact: json['modelArtifact']?.toString(),
      weatherSource: json['weatherSource']?.toString(),
      predictionStd: (json['predictionStd'] as num?)?.toDouble(),
      directModelPrediction: (json['directModelPrediction'] as num?)?.toDouble(),
      persistencePrediction: (json['persistencePrediction'] as num?)?.toDouble(),
      blendedPrediction: (json['blendedPrediction'] as num?)?.toDouble(),
      confidence: (json['confidence'] as num?)?.toDouble(),
    );
  }
}
