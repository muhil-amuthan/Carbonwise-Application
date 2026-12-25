import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:google_maps_flutter/google_maps_flutter.dart';
import 'package:provider/provider.dart';
import '../../core/constants/app_constants.dart';
import '../../core/theme/app_theme.dart';
import '../../models/household_model.dart';
import '../../providers/household_provider.dart';

class HouseholdFormScreen extends StatefulWidget {
  final Household? existing;

  const HouseholdFormScreen({super.key, this.existing});

  @override
  State<HouseholdFormScreen> createState() => _HouseholdFormScreenState();
}

class _HouseholdFormScreenState extends State<HouseholdFormScreen> {
  final _formKey = GlobalKey<FormState>();

  late final TextEditingController _nameCtrl;
  late final TextEditingController _addressCtrl;
  late final TextEditingController _cityCtrl;
  late final TextEditingController _stateCtrl;
  late final TextEditingController _countryCtrl;
  late final TextEditingController _latCtrl;
  late final TextEditingController _lngCtrl;
  late final TextEditingController _meterCtrl;
  late final TextEditingController _occupantsCtrl;
  late final TextEditingController _areaCtrl;

  String _locationSource = 'MANUAL';
  bool _isPrimary = false;
  String? _localError;

  bool get _isEditing => widget.existing != null;

  @override
  void initState() {
    super.initState();
    final h = widget.existing;
    _nameCtrl = TextEditingController(text: h?.name ?? '');
    _addressCtrl = TextEditingController(text: h?.address ?? '');
    _cityCtrl = TextEditingController(text: h?.city ?? '');
    _stateCtrl = TextEditingController(text: h?.state ?? '');
    _countryCtrl = TextEditingController(text: h?.country ?? '');
    _latCtrl = TextEditingController(
      text: h?.latitude != null ? h!.latitude!.toStringAsFixed(6) : '',
    );
    _lngCtrl = TextEditingController(
      text: h?.longitude != null ? h!.longitude!.toStringAsFixed(6) : '',
    );
    _meterCtrl = TextEditingController(text: h?.meterNumber ?? '');
    _occupantsCtrl =
        TextEditingController(text: h?.occupants?.toString() ?? '');
    _areaCtrl = TextEditingController(text: h?.areaSqm?.toString() ?? '');
    _locationSource = h?.locationSource ?? 'MANUAL';
    _isPrimary = h?.isPrimary ?? false;
  }

  @override
  void dispose() {
    _nameCtrl.dispose();
    _addressCtrl.dispose();
    _cityCtrl.dispose();
    _stateCtrl.dispose();
    _countryCtrl.dispose();
    _latCtrl.dispose();
    _lngCtrl.dispose();
    _meterCtrl.dispose();
    _occupantsCtrl.dispose();
    _areaCtrl.dispose();
    super.dispose();
  }

  double? _parseOptDouble(String raw) {
    final trimmed = raw.trim();
    if (trimmed.isEmpty) return null;
    final val = double.tryParse(trimmed);
    return (val != null && val.isFinite) ? val : null;
  }

  String _previewRegion() {
    return Household.previewGridRegion(
      latitude: _parseOptDouble(_latCtrl.text),
      longitude: _parseOptDouble(_lngCtrl.text),
      country: _countryCtrl.text,
    );
  }

  Future<void> _openMapPicker() async {
    final initialLat = _parseOptDouble(_latCtrl.text) ?? AppConstants.defaultLat;
    final initialLng = _parseOptDouble(_lngCtrl.text) ?? AppConstants.defaultLng;

    final result = await Navigator.of(context).push<_PickedLocation>(
      MaterialPageRoute(
        builder: (_) => HomeLocationPickerScreen(
          initialLatitude: initialLat,
          initialLongitude: initialLng,
        ),
      ),
    );
    if (result == null || !mounted) return;
    setState(() {
      _latCtrl.text = result.latitude.toStringAsFixed(6);
      _lngCtrl.text = result.longitude.toStringAsFixed(6);
      if (result.address != null && result.address!.isNotEmpty) {
        _addressCtrl.text = result.address!;
      }
      if (result.city != null && result.city!.isNotEmpty) {
        _cityCtrl.text = result.city!;
      }
      if (result.state != null && result.state!.isNotEmpty) {
        _stateCtrl.text = result.state!;
      }
      if (result.country != null && result.country!.isNotEmpty) {
        _countryCtrl.text = result.country!;
      }
      _locationSource = 'MAP_PIN';
    });
  }

  Future<void> _submit() async {
    setState(() => _localError = null);
    if (!_formKey.currentState!.validate()) return;

    final latRaw = _latCtrl.text.trim();
    final lngRaw = _lngCtrl.text.trim();
    if (latRaw.isNotEmpty != lngRaw.isNotEmpty) {
      setState(() =>
          _localError = 'Provide both latitude and longitude, or leave both blank.');
      return;
    }

    final lat = _parseOptDouble(latRaw);
    final lng = _parseOptDouble(lngRaw);
    if (latRaw.isNotEmpty && (lat == null || lat < -90 || lat > 90)) {
      setState(() => _localError = 'Latitude must be between -90 and 90.');
      return;
    }
    if (lngRaw.isNotEmpty && (lng == null || lng < -180 || lng > 180)) {
      setState(() => _localError = 'Longitude must be between -180 and 180.');
      return;
    }

    final occupantsRaw = _occupantsCtrl.text.trim();
    final occupants =
        occupantsRaw.isNotEmpty ? int.tryParse(occupantsRaw) : null;
    if (occupantsRaw.isNotEmpty && (occupants == null || occupants < 1)) {
      setState(() => _localError = 'Occupants must be a positive integer.');
      return;
    }

    final areaRaw = _areaCtrl.text.trim();
    final area = areaRaw.isNotEmpty ? double.tryParse(areaRaw) : null;
    if (areaRaw.isNotEmpty && (area == null || !area.isFinite || area <= 0)) {
      setState(() => _localError = 'Area (sqm) must be greater than 0.');
      return;
    }

    final payload = <String, dynamic>{
      'name': _nameCtrl.text.trim(),
      if (_addressCtrl.text.trim().isNotEmpty)
        'address': _addressCtrl.text.trim(),
      if (_cityCtrl.text.trim().isNotEmpty) 'city': _cityCtrl.text.trim(),
      if (_stateCtrl.text.trim().isNotEmpty) 'state': _stateCtrl.text.trim(),
      if (_countryCtrl.text.trim().isNotEmpty)
        'country': _countryCtrl.text.trim(),
      if (lat != null) 'latitude': lat,
      if (lng != null) 'longitude': lng,
      'locationSource': _locationSource,
      if (_meterCtrl.text.trim().isNotEmpty)
        'meterNumber': _meterCtrl.text.trim(),
      if (occupants != null) 'occupants': occupants,
      if (area != null) 'areaSqm': area,
      'isPrimary': _isPrimary,
    };

    final provider = context.read<HouseholdProvider>();
    final saved = _isEditing
        ? await provider.updateHousehold(widget.existing!.id, payload)
        : await provider.createHousehold(payload);

    if (!mounted) return;
    if (saved != null) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(_isEditing
              ? 'Household updated (${saved.gridRegion}).'
              : 'Household created (${saved.gridRegion}).'),
          backgroundColor: AppTheme.primaryGreen,
        ),
      );
      context.pop();
    } else {
      setState(() => _localError = provider.error ?? 'Failed to save household.');
    }
  }

  @override
  Widget build(BuildContext context) {
    final provider = context.watch<HouseholdProvider>();
    final regionPreview = _previewRegion();
    final isSupported = regionPreview == Household.regionIndiaProxy;

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: Text(_isEditing ? 'Edit Household' : 'New Household'),
      ),
      body: Form(
        key: _formKey,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            if (_localError != null)
              Container(
                margin: const EdgeInsets.only(bottom: 14),
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppTheme.primaryRed.withValues(alpha: 0.14),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(
                      color: AppTheme.primaryRed.withValues(alpha: 0.45)),
                ),
                child: Text(_localError!,
                    style: const TextStyle(color: Colors.white)),
              ),
            TextFormField(
              controller: _nameCtrl,
              decoration: const InputDecoration(
                labelText: 'Household Name *',
                hintText: 'e.g., Main Home',
              ),
              validator: (v) {
                if (v == null || v.trim().isEmpty) {
                  return 'Household name is required.';
                }
                if (v.trim().length > 120) {
                  return 'Name must be 120 characters or fewer.';
                }
                return null;
              },
            ),
            const SizedBox(height: 14),
            OutlinedButton.icon(
              onPressed: _openMapPicker,
              icon: const Icon(Icons.map_outlined, color: AppTheme.primaryCyan),
              label: const Text('Pick Home Location on Google Map'),
              style: OutlinedButton.styleFrom(
                foregroundColor: AppTheme.primaryCyan,
                side: BorderSide(
                    color: AppTheme.primaryCyan.withValues(alpha: 0.5)),
                padding: const EdgeInsets.symmetric(vertical: 14),
              ),
            ),
            const SizedBox(height: 8),
            const Text(
              'GPS/map pin is optional and identifies the electricity-grid region only. If GPS permission is denied or map tiles are unavailable, enter address or coordinates manually below. Electricity consumption is never inferred from GPS.',
              style: TextStyle(fontSize: 11, color: Colors.white60),
            ),
            const SizedBox(height: 14),
            TextFormField(
              controller: _addressCtrl,
              decoration: const InputDecoration(
                labelText: 'Street Address',
                hintText: 'Optional manual entry',
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: TextFormField(
                    controller: _cityCtrl,
                    decoration: const InputDecoration(labelText: 'City'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: TextFormField(
                    controller: _stateCtrl,
                    decoration: const InputDecoration(labelText: 'State'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            TextFormField(
              controller: _countryCtrl,
              onChanged: (_) => setState(() {}),
              decoration: const InputDecoration(
                labelText: 'Country',
                hintText: 'e.g., India',
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: TextFormField(
                    controller: _latCtrl,
                    onChanged: (_) => setState(() {
                      _locationSource = 'MANUAL';
                    }),
                    keyboardType: const TextInputType.numberWithOptions(
                        decimal: true, signed: true),
                    decoration:
                        const InputDecoration(labelText: 'Latitude (-90..90)'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: TextFormField(
                    controller: _lngCtrl,
                    onChanged: (_) => setState(() {
                      _locationSource = 'MANUAL';
                    }),
                    keyboardType: const TextInputType.numberWithOptions(
                        decimal: true, signed: true),
                    decoration: const InputDecoration(
                        labelText: 'Longitude (-180..180)'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: (isSupported ? AppTheme.primaryYellow : Colors.white24)
                    .withValues(alpha: 0.12),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(
                  color: (isSupported ? AppTheme.primaryYellow : Colors.white38)
                      .withValues(alpha: 0.4),
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'Detected Grid Region: $regionPreview',
                    style: TextStyle(
                      fontWeight: FontWeight.w700,
                      fontSize: 12,
                      color:
                          isSupported ? AppTheme.primaryYellow : Colors.white70,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    isSupported
                        ? 'All-India National Grid Proxy (historical/forecast proxy; not Tamil Nadu-only live telemetry).'
                        : 'No supported regional carbon-intensity feed for this location yet. Calculations will be labeled UNAVAILABLE unless you supply a custom factor.',
                    style: const TextStyle(fontSize: 11, color: Colors.white60),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 14),
            TextFormField(
              controller: _meterCtrl,
              decoration: const InputDecoration(
                labelText: 'Electricity Meter Number (optional)',
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: TextFormField(
                    controller: _occupantsCtrl,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(labelText: 'Occupants'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: TextFormField(
                    controller: _areaCtrl,
                    keyboardType:
                        const TextInputType.numberWithOptions(decimal: true),
                    decoration:
                        const InputDecoration(labelText: 'Area (sqm)'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text('Set as Primary Household',
                  style: TextStyle(color: Colors.white)),
              value: _isPrimary,
              activeThumbColor: AppTheme.primaryGreen,
              onChanged: (v) => setState(() => _isPrimary = v),
            ),
            const SizedBox(height: 18),
            SizedBox(
              height: 50,
              child: ElevatedButton(
                onPressed: provider.isSubmitting ? null : _submit,
                child: provider.isSubmitting
                    ? const SizedBox(
                        width: 22,
                        height: 22,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: AppTheme.backgroundDark,
                        ),
                      )
                    : Text(_isEditing ? 'Save Changes' : 'Create Household'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _PickedLocation {
  final double latitude;
  final double longitude;
  final String? address;
  final String? city;
  final String? state;
  final String? country;

  const _PickedLocation({
    required this.latitude,
    required this.longitude,
    this.address,
    this.city,
    this.state,
    this.country,
  });
}

class HomeLocationPickerScreen extends StatefulWidget {
  final double initialLatitude;
  final double initialLongitude;

  const HomeLocationPickerScreen({
    super.key,
    required this.initialLatitude,
    required this.initialLongitude,
  });

  @override
  State<HomeLocationPickerScreen> createState() =>
      _HomeLocationPickerScreenState();
}

class _HomeLocationPickerScreenState extends State<HomeLocationPickerScreen> {
  GoogleMapController? _mapController;
  final _searchCtrl = TextEditingController();
  final Dio _dio = Dio(BaseOptions(
    connectTimeout: const Duration(seconds: 10),
    receiveTimeout: const Duration(seconds: 10),
    headers: const {'Accept': 'application/json'},
  ));

  late LatLng _selected;
  String? _address;
  String? _city;
  String? _state;
  String? _country;
  bool _searching = false;
  String? _statusMsg;

  @override
  void initState() {
    super.initState();
    _selected = LatLng(widget.initialLatitude, widget.initialLongitude);
  }

  @override
  void dispose() {
    _searchCtrl.dispose();
    _mapController?.dispose();
    super.dispose();
  }

  Future<void> _searchAddress() async {
    final query = _searchCtrl.text.trim();
    if (query.isEmpty) return;
    setState(() {
      _searching = true;
      _statusMsg = null;
    });

    try {
      final resp = await _dio.get(
        'https://nominatim.openstreetmap.org/search',
        queryParameters: {
          'q': query,
          'format': 'jsonv2',
          'addressdetails': 1,
          'limit': 1,
        },
        options: Options(
          headers: const {'User-Agent': 'CarbonWiseMobile/1.0'},
        ),
      );
      if (resp.data is List && (resp.data as List).isNotEmpty) {
        final item = Map<String, dynamic>.from((resp.data as List).first as Map);
        final lat = double.tryParse(item['lat']?.toString() ?? '');
        final lng = double.tryParse(item['lon']?.toString() ?? '');
        if (lat != null && lng != null) {
          final addrMap = item['address'] is Map
              ? Map<String, dynamic>.from(item['address'] as Map)
              : <String, dynamic>{};
          setState(() {
            _selected = LatLng(lat, lng);
            _address = item['display_name']?.toString();
            _city = (addrMap['city'] ?? addrMap['town'] ?? addrMap['village'])
                ?.toString();
            _state = addrMap['state']?.toString();
            _country = addrMap['country']?.toString();
            _statusMsg = _address;
          });
          _mapController?.animateCamera(CameraUpdate.newLatLngZoom(_selected, 14));
          return;
        }
      }
      setState(() => _statusMsg =
          'No matching address found. Tap the map or enter coordinates manually.');
    } catch (_) {
      setState(() => _statusMsg =
          'Address search unavailable. Tap the map or go back to enter coordinates manually.');
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final region = Household.previewGridRegion(
      latitude: _selected.latitude,
      longitude: _selected.longitude,
      country: _country,
    );

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Select Home Location'),
        actions: [
          TextButton(
            onPressed: () {
              Navigator.of(context).pop(
                _PickedLocation(
                  latitude: _selected.latitude,
                  longitude: _selected.longitude,
                  address: _address,
                  city: _city,
                  state: _state,
                  country: _country,
                ),
              );
            },
            child: const Text(
              'USE PIN',
              style: TextStyle(
                color: AppTheme.primaryGreen,
                fontWeight: FontWeight.w800,
              ),
            ),
          ),
        ],
      ),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.all(12),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _searchCtrl,
                    onSubmitted: (_) => _searchAddress(),
                    decoration: const InputDecoration(
                      hintText: 'Search address or city...',
                      isDense: true,
                      prefixIcon: Icon(Icons.search),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                ElevatedButton(
                  onPressed: _searching ? null : _searchAddress,
                  style: ElevatedButton.styleFrom(
                    padding: const EdgeInsets.symmetric(
                        horizontal: 14, vertical: 12),
                  ),
                  child: _searching
                      ? const SizedBox(
                          width: 16,
                          height: 16,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: AppTheme.backgroundDark,
                          ),
                        )
                      : const Text('Find'),
                ),
              ],
            ),
          ),
          Expanded(
            child: GoogleMap(
              initialCameraPosition: CameraPosition(
                target: _selected,
                zoom: AppConstants.defaultZoom,
              ),
              onMapCreated: (c) => _mapController = c,
              onTap: (pos) {
                setState(() {
                  _selected = pos;
                  _statusMsg = null;
                });
              },
              markers: {
                Marker(
                  markerId: const MarkerId('home_pin'),
                  position: _selected,
                  draggable: true,
                  onDragEnd: (pos) => setState(() => _selected = pos),
                  infoWindow: const InfoWindow(title: 'Home Location'),
                ),
              },
            ),
          ),
          Container(
            width: double.infinity,
            padding: const EdgeInsets.all(14),
            color: AppTheme.surfaceDark,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Pin: ${_selected.latitude.toStringAsFixed(6)}, ${_selected.longitude.toStringAsFixed(6)} • Region: $region',
                  style: const TextStyle(
                    color: Colors.white,
                    fontWeight: FontWeight.w600,
                    fontSize: 12,
                  ),
                ),
                if (_statusMsg != null) ...[
                  const SizedBox(height: 4),
                  Text(
                    _statusMsg!,
                    style: const TextStyle(color: Colors.white70, fontSize: 11),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                ],
                const SizedBox(height: 4),
                const Text(
                  'Tap map or drag marker to move. If map tiles do not render (missing Maps API key), go back and enter coordinates manually.',
                  style: TextStyle(color: Colors.white54, fontSize: 10),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
