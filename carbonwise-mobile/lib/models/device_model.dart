class Device {
  final String id;
  final String userId;
  final String name;
  final String type;
  final double powerRating;
  final bool isActive;
  final bool isScheduled;
  final String? scheduleId;
  final DateTime createdAt;
  final String? customLocation;

  double get power => powerRating;
  bool get isOn => isActive;
  String get status => isActive ? 'ONLINE' : 'OFFLINE';
  String get location => customLocation ?? 'Sector 3 • Bay A';

  Device({
    required this.id,
    required this.userId,
    required this.name,
    required this.type,
    required this.powerRating,
    this.isActive = false,
    this.isScheduled = false,
    this.scheduleId,
    this.customLocation,
    required this.createdAt,
  });

  factory Device.fromJson(Map<String, dynamic> json) {
    return Device(
      id: json['id']?.toString() ?? '',
      userId: json['userId']?.toString() ?? '',
      name: json['name']?.toString() ?? '',
      type: json['type']?.toString() ?? '',
      powerRating: (json['powerRating'] as num?)?.toDouble() ?? 0.0,
      isActive: json['isActive'] == true,
      isScheduled: json['isScheduled'] == true,
      scheduleId: json['scheduleId']?.toString(),
      createdAt: json['createdAt'] != null
          ? (DateTime.tryParse(json['createdAt'].toString()) ?? DateTime.now())
          : DateTime.now(),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'userId': userId,
      'name': name,
      'type': type,
      'powerRating': powerRating,
      'isActive': isActive,
      'isScheduled': isScheduled,
      'scheduleId': scheduleId,
      'createdAt': createdAt.toIso8601String(),
    };
  }
}
