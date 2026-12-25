class Household {
  static const String regionIndiaProxy = 'IN_NATIONAL_GRID_PROXY';
  static const String regionUnsupported = 'UNSUPPORTED';

  final String id;
  final String? userId;
  final String name;
  final String? address;
  final String? city;
  final String? state;
  final String? country;
  final double? latitude;
  final double? longitude;
  final String gridRegion;
  final String? gridRegionLabel;
  final String? gridRegionNote;
  final bool gridRegionSupported;
  final String locationSource;
  final String? meterNumber;
  final int? occupants;
  final double? areaSqm;
  final bool isPrimary;
  final String? createdAt;
  final String? updatedAt;

  const Household({
    required this.id,
    this.userId,
    required this.name,
    this.address,
    this.city,
    this.state,
    this.country,
    this.latitude,
    this.longitude,
    required this.gridRegion,
    this.gridRegionLabel,
    this.gridRegionNote,
    required this.gridRegionSupported,
    this.locationSource = 'MANUAL',
    this.meterNumber,
    this.occupants,
    this.areaSqm,
    this.isPrimary = false,
    this.createdAt,
    this.updatedAt,
  });

  bool get hasCoordinates => latitude != null && longitude != null;

  String get displayLocation {
    final parts = [city, state, country]
        .where((s) => s != null && s.trim().isNotEmpty)
        .map((s) => s!.trim())
        .toList();
    if (parts.isNotEmpty) return parts.join(', ');
    if (address != null && address!.trim().isNotEmpty) return address!.trim();
    if (hasCoordinates) {
      return '${latitude!.toStringAsFixed(4)}, ${longitude!.toStringAsFixed(4)}';
    }
    return 'No location saved';
  }

  /// Mirrors backend GridRegionResolver strictly for live form preview.
  static String previewGridRegion({
    double? latitude,
    double? longitude,
    String? country,
  }) {
    if (latitude != null &&
        longitude != null &&
        latitude.isFinite &&
        longitude.isFinite) {
      if (latitude >= 6.5 &&
          latitude <= 37.5 &&
          longitude >= 68.0 &&
          longitude <= 97.5) {
        return regionIndiaProxy;
      }
      return regionUnsupported;
    }
    if (country != null && country.trim().toLowerCase() == 'india') {
      return regionIndiaProxy;
    }
    return regionUnsupported;
  }

  factory Household.fromJson(Map<String, dynamic> json) {
    final id = json['id']?.toString();
    final name = json['name']?.toString();
    if (id == null || id.isEmpty) {
      throw const FormatException('Household response missing id');
    }
    if (name == null || name.isEmpty) {
      throw const FormatException('Household response missing name');
    }
    final lat = (json['latitude'] as num?)?.toDouble();
    final lng = (json['longitude'] as num?)?.toDouble();
    final region = json['gridRegion']?.toString() ?? regionUnsupported;

    return Household(
      id: id,
      userId: json['userId']?.toString(),
      name: name,
      address: json['address']?.toString(),
      city: json['city']?.toString(),
      state: json['state']?.toString(),
      country: json['country']?.toString(),
      latitude: (lat != null && lat.isFinite) ? lat : null,
      longitude: (lng != null && lng.isFinite) ? lng : null,
      gridRegion: region,
      gridRegionLabel: json['gridRegionLabel']?.toString(),
      gridRegionNote: json['gridRegionNote']?.toString(),
      gridRegionSupported: json['gridRegionSupported'] == true,
      locationSource: json['locationSource']?.toString() ?? 'MANUAL',
      meterNumber: json['meterNumber']?.toString(),
      occupants: (json['occupants'] as num?)?.toInt(),
      areaSqm: (json['areaSqm'] as num?)?.toDouble(),
      isPrimary: json['isPrimary'] == true,
      createdAt: json['createdAt']?.toString(),
      updatedAt: json['updatedAt']?.toString(),
    );
  }

  Map<String, dynamic> toRequestJson() {
    return {
      'name': name.trim(),
      if (address != null && address!.trim().isNotEmpty) 'address': address!.trim(),
      if (city != null && city!.trim().isNotEmpty) 'city': city!.trim(),
      if (state != null && state!.trim().isNotEmpty) 'state': state!.trim(),
      if (country != null && country!.trim().isNotEmpty) 'country': country!.trim(),
      if (latitude != null) 'latitude': latitude,
      if (longitude != null) 'longitude': longitude,
      'locationSource': locationSource,
      if (meterNumber != null && meterNumber!.trim().isNotEmpty)
        'meterNumber': meterNumber!.trim(),
      if (occupants != null) 'occupants': occupants,
      if (areaSqm != null) 'areaSqm': areaSqm,
      'isPrimary': isPrimary,
    };
  }
}
