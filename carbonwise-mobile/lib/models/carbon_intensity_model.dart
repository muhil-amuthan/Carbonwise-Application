class CarbonIntensity {
  final double intensity;
  final double solarWindPercent;
  final double hydroPercent;
  final double gasPercent;
  final double coalPercent;
  final String status;
  final DateTime timestamp;

  CarbonIntensity({
    required this.intensity,
    required this.solarWindPercent,
    required this.hydroPercent,
    required this.gasPercent,
    required this.coalPercent,
    required this.status,
    required this.timestamp,
  });

  double get renewablePercent => solarWindPercent + hydroPercent;

  factory CarbonIntensity.fromJson(Map<String, dynamic> json) {
    final intensity = (json['intensity'] as num?)?.toDouble();
    if (intensity == null) {
      throw const FormatException('CarbonIntensity payload missing numeric intensity');
    }
    return CarbonIntensity(
      intensity: intensity,
      solarWindPercent: (json['solarWindPercent'] as num?)?.toDouble() ?? 0.0,
      hydroPercent: (json['hydroPercent'] as num?)?.toDouble() ?? 0.0,
      gasPercent: (json['gasPercent'] as num?)?.toDouble() ?? 0.0,
      coalPercent: (json['coalPercent'] as num?)?.toDouble() ?? 0.0,
      status: json['status']?.toString() ?? 'UNKNOWN',
      timestamp: json['timestamp'] != null
          ? (DateTime.tryParse(json['timestamp'].toString()) ?? DateTime.now())
          : DateTime.now(),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'intensity': intensity,
      'solarWindPercent': solarWindPercent,
      'hydroPercent': hydroPercent,
      'gasPercent': gasPercent,
      'coalPercent': coalPercent,
      'status': status,
      'timestamp': timestamp.toIso8601String(),
    };
  }
}
