import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../models/electricity_consumption_model.dart';
import '../../models/emission_summary_model.dart';
import '../../providers/household_provider.dart';

class HouseholdDetailScreen extends StatefulWidget {
  final String householdId;

  const HouseholdDetailScreen({super.key, required this.householdId});

  @override
  State<HouseholdDetailScreen> createState() => _HouseholdDetailScreenState();
}

class _HouseholdDetailScreenState extends State<HouseholdDetailScreen> {
  String _filterType = 'ALL'; // ALL | DAILY | MONTHLY

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      context
          .read<HouseholdProvider>()
          .loadHouseholdDetail(widget.householdId);
    });
  }

  Future<void> _refresh() {
    return context.read<HouseholdProvider>().loadHouseholdDetail(
          widget.householdId,
          entryType: _filterType == 'ALL' ? null : _filterType,
        );
  }

  void _openAddReadingSheet() {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: AppTheme.surfaceDark,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => _AddReadingSheet(householdId: widget.householdId),
    );
  }

  Future<void> _confirmDeleteReading(ElectricityConsumption reading) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: AppTheme.cardDark,
        title: const Text('Delete reading?',
            style: TextStyle(color: Colors.white)),
        content: Text(
          'Remove ${reading.consumptionKwh.toStringAsFixed(2)} kWh (${reading.entryType})?',
          style: const TextStyle(color: Colors.white70),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text('Cancel'),
          ),
          ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: AppTheme.primaryRed,
              foregroundColor: Colors.white,
            ),
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text('Delete'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    final ok = await context
        .read<HouseholdProvider>()
        .deleteReading(widget.householdId, reading.id);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(ok
            ? 'Reading deleted.'
            : (context.read<HouseholdProvider>().error ?? 'Delete failed.')),
        backgroundColor: ok ? AppTheme.primaryGreen : AppTheme.primaryRed,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final provider = context.watch<HouseholdProvider>();
    final h = provider.selectedHousehold;
    final summary = provider.emissionsSummary;

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: Text(h?.name ?? 'Household Details'),
        actions: [
          if (h != null)
            IconButton(
              icon: const Icon(Icons.edit_outlined),
              tooltip: 'Edit household',
              onPressed: () async {
                await context.push('/households/edit', extra: h);
                if (mounted) _refresh();
              },
            ),
          IconButton(
            icon: const Icon(Icons.refresh),
            tooltip: 'Refresh',
            onPressed: provider.isDetailLoading ? null : _refresh,
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        backgroundColor: AppTheme.primaryGreen,
        foregroundColor: AppTheme.backgroundDark,
        onPressed: _openAddReadingSheet,
        icon: const Icon(Icons.bolt),
        label: const Text('Add Reading',
            style: TextStyle(fontWeight: FontWeight.w700)),
      ),
      body: provider.isDetailLoading && h == null
          ? const Center(
              child: CircularProgressIndicator(color: AppTheme.primaryGreen),
            )
          : RefreshIndicator(
              color: AppTheme.primaryGreen,
              onRefresh: _refresh,
              child: ListView(
                padding: const EdgeInsets.fromLTRB(16, 16, 16, 92),
                children: [
                  if (provider.error != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: AppTheme.primaryRed.withValues(alpha: 0.14),
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(
                            color: AppTheme.primaryRed.withValues(alpha: 0.45)),
                      ),
                      child: Text(provider.error!,
                          style: const TextStyle(color: Colors.white)),
                    ),
                  if (h != null) _buildHeaderCard(h),
                  const SizedBox(height: 14),
                  if (summary != null) _buildEmissionsSummaryCard(summary),
                  const SizedBox(height: 18),
                  _buildFilterRow(),
                  const SizedBox(height: 10),
                  if (provider.readings.isEmpty)
                    Container(
                      padding: const EdgeInsets.all(20),
                      decoration: BoxDecoration(
                        color: AppTheme.surfaceDark,
                        borderRadius: BorderRadius.circular(14),
                        border: Border.all(color: AppTheme.cardBorder),
                      ),
                      child: const Text(
                        'No electricity readings recorded yet. Tap "Add Reading" to enter daily or monthly kWh or meter readings.',
                        textAlign: TextAlign.center,
                        style: TextStyle(color: Colors.white70),
                      ),
                    )
                  else
                    ...provider.readings.map((r) => _ReadingCard(
                          reading: r,
                          onDelete: () => _confirmDeleteReading(r),
                        )),
                ],
              ),
            ),
    );
  }

  Widget _buildHeaderCard(dynamic h) {
    final supported = h.gridRegionSupported as bool;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                const Icon(Icons.home_outlined, color: AppTheme.primaryGreen),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    h.displayLocation as String,
                    style: const TextStyle(
                        color: Colors.white,
                        fontWeight: FontWeight.w600,
                        fontSize: 13),
                  ),
                ),
              ],
            ),
            if (h.hasCoordinates as bool) ...[
              const SizedBox(height: 4),
              Text(
                'Coordinates: ${(h.latitude as double).toStringAsFixed(5)}, ${(h.longitude as double).toStringAsFixed(5)} (${h.locationSource})',
                style: const TextStyle(color: Colors.white60, fontSize: 11),
              ),
            ],
            const SizedBox(height: 8),
            Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: (supported ? AppTheme.primaryYellow : Colors.white24)
                    .withValues(alpha: 0.12),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Text(
                '${h.gridRegion}: ${h.gridRegionNote ?? ''}',
                style: TextStyle(
                  fontSize: 11,
                  color: supported ? AppTheme.primaryYellow : Colors.white70,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildEmissionsSummaryCard(HouseholdEmissionsSummary summary) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                const Text(
                  'CARBON EMISSION SUMMARY',
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.8,
                    color: Colors.white,
                  ),
                ),
                _badge(
                  summary.isLive ? 'LIVE' : 'NON-LIVE',
                  summary.isLive
                      ? AppTheme.primaryGreen
                      : AppTheme.primaryYellow,
                ),
              ],
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: _metric(
                    'Total Consumption',
                    '${summary.totalConsumptionKwh.toStringAsFixed(2)} kWh',
                    AppTheme.primaryCyan,
                  ),
                ),
                Expanded(
                  child: _metric(
                    'Total Emissions',
                    summary.unavailableCount == summary.entryCount &&
                            summary.entryCount > 0
                        ? 'Unavailable'
                        : '${summary.totalEmissionKgCo2e.toStringAsFixed(3)} kg CO₂e',
                    AppTheme.primaryGreen,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 8,
              runSpacing: 6,
              children: [
                _badge(
                  'MEASURED: ${summary.measuredEmissionKgCo2e.toStringAsFixed(2)} kg',
                  AppTheme.primaryGreen,
                ),
                _badge(
                  'ESTIMATED: ${summary.estimatedEmissionKgCo2e.toStringAsFixed(2)} kg',
                  AppTheme.primaryCyan,
                ),
                _badge(
                  'PREDICTED: ${summary.predictedEmissionKgCo2e.toStringAsFixed(2)} kg',
                  AppTheme.primaryYellow,
                ),
                if (summary.unavailableCount > 0)
                  _badge(
                    'UNAVAILABLE: ${summary.unavailableCount} entries',
                    AppTheme.primaryRed,
                  ),
              ],
            ),
            const SizedBox(height: 10),
            Text(
              summary.formula,
              style: const TextStyle(
                fontSize: 11,
                fontFamily: 'monospace',
                color: Colors.white70,
              ),
            ),
            if (summary.limitation != null &&
                summary.limitation!.isNotEmpty) ...[
              const SizedBox(height: 6),
              Text(
                summary.limitation!,
                style: const TextStyle(fontSize: 11, color: Colors.white60),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildFilterRow() {
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        const Text(
          'CONSUMPTION HISTORY',
          style: TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w800,
            letterSpacing: 0.8,
            color: Colors.white,
          ),
        ),
        Wrap(
          spacing: 6,
          children: ['ALL', 'DAILY', 'MONTHLY'].map((t) {
            final selected = _filterType == t;
            return ChoiceChip(
              label: Text(t, style: const TextStyle(fontSize: 10)),
              selected: selected,
              selectedColor: AppTheme.primaryGreen.withValues(alpha: 0.25),
              onSelected: (_) {
                setState(() => _filterType = t);
                _refresh();
              },
            );
          }).toList(),
        ),
      ],
    );
  }

  Widget _metric(String label, String value, Color color) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label,
            style: const TextStyle(fontSize: 10, color: Colors.white60)),
        const SizedBox(height: 2),
        Text(value,
            style: TextStyle(
                fontSize: 16, fontWeight: FontWeight.w800, color: color)),
      ],
    );
  }

  Widget _badge(String text, Color color) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.14),
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: color.withValues(alpha: 0.35)),
      ),
      child: Text(
        text,
        style: TextStyle(
            fontSize: 10, fontWeight: FontWeight.w700, color: color),
      ),
    );
  }
}

class _ReadingCard extends StatelessWidget {
  final ElectricityConsumption reading;
  final VoidCallback onDelete;

  const _ReadingCard({required this.reading, required this.onDelete});

  Color _classificationColor(String cls) {
    switch (cls.toUpperCase()) {
      case 'MEASURED':
        return AppTheme.primaryGreen;
      case 'ESTIMATED':
        return AppTheme.primaryCyan;
      case 'PREDICTED':
        return AppTheme.primaryYellow;
      default:
        return AppTheme.primaryRed;
    }
  }

  @override
  Widget build(BuildContext context) {
    final em = reading.emission;
    final clsColor = _classificationColor(em?.classification ?? 'UNAVAILABLE');

    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '${reading.consumptionKwh.toStringAsFixed(2)} kWh • ${reading.entryType}',
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w700,
                      color: Colors.white,
                    ),
                  ),
                ),
                if (em != null)
                  Container(
                    padding:
                        const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
                    decoration: BoxDecoration(
                      color: clsColor.withValues(alpha: 0.15),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: Text(
                      em.classification,
                      style: TextStyle(
                          fontSize: 10,
                          fontWeight: FontWeight.bold,
                          color: clsColor),
                    ),
                  ),
                IconButton(
                  icon: const Icon(Icons.delete_outline,
                      size: 18, color: Colors.white54),
                  onPressed: onDelete,
                  tooltip: 'Delete reading',
                ),
              ],
            ),
            Text(
              'Period: ${reading.periodStart} → ${reading.periodEnd}',
              style: const TextStyle(fontSize: 11, color: Colors.white60),
            ),
            if (reading.previousMeterReading != null &&
                reading.meterReading != null)
              Text(
                'Meter: ${reading.previousMeterReading} → ${reading.meterReading}',
                style: const TextStyle(fontSize: 11, color: Colors.white60),
              ),
            const SizedBox(height: 6),
            if (em != null && !em.isUnavailable)
              Text(
                'Emissions: ${em.emissionKgCo2e!.toStringAsFixed(4)} kg CO₂e (${em.carbonIntensityGco2ePerKwh?.toStringAsFixed(1)} g/kWh • ${em.intensitySource})',
                style: TextStyle(fontSize: 11, color: clsColor),
              )
            else
              Text(
                'Emissions: Unavailable (${em?.limitation ?? 'No supported regional grid data'})',
                style:
                    const TextStyle(fontSize: 11, color: AppTheme.primaryRed),
              ),
            if (reading.notes != null && reading.notes!.isNotEmpty) ...[
              const SizedBox(height: 4),
              Text('Note: ${reading.notes}',
                  style: const TextStyle(fontSize: 11, color: Colors.white54)),
            ],
          ],
        ),
      ),
    );
  }
}

class _AddReadingSheet extends StatefulWidget {
  final String householdId;

  const _AddReadingSheet({required this.householdId});

  @override
  State<_AddReadingSheet> createState() => _AddReadingSheetState();
}

class _AddReadingSheetState extends State<_AddReadingSheet> {
  String _entryType = 'MONTHLY';
  String _readingSource = 'MANUAL';
  final _kwhCtrl = TextEditingController();
  final _prevMeterCtrl = TextEditingController();
  final _currMeterCtrl = TextEditingController();
  final _meterIdCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  late DateTime _periodStart;
  late DateTime _periodEnd;
  String? _formError;

  @override
  void initState() {
    super.initState();
    final now = DateTime.now();
    _periodStart = DateTime(now.year, now.month, 1, 0, 0);
    _periodEnd = DateTime(now.year, now.month, now.day, 23, 59);
    if (!_periodEnd.isAfter(_periodStart)) {
      _periodEnd = _periodStart.add(const Duration(hours: 24));
    }
  }

  @override
  void dispose() {
    _kwhCtrl.dispose();
    _prevMeterCtrl.dispose();
    _currMeterCtrl.dispose();
    _meterIdCtrl.dispose();
    _notesCtrl.dispose();
    super.dispose();
  }

  String _formatIsoLocal(DateTime dt) {
    String two(int n) => n.toString().padLeft(2, '0');
    return '${dt.year}-${two(dt.month)}-${two(dt.day)}T${two(dt.hour)}:${two(dt.minute)}:00';
  }

  Future<void> _pickDate(bool isStart) async {
    final initial = isStart ? _periodStart : _periodEnd;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(2015),
      lastDate: DateTime(2035),
    );
    if (picked == null || !mounted) return;
    setState(() {
      if (isStart) {
        _periodStart = DateTime(picked.year, picked.month, picked.day, 0, 0);
      } else {
        _periodEnd = DateTime(picked.year, picked.month, picked.day, 23, 59);
      }
    });
  }

  Future<void> _save() async {
    setState(() => _formError = null);
    if (!_periodEnd.isAfter(_periodStart)) {
      setState(() => _formError = 'Period end must be after period start.');
      return;
    }

    final kwhRaw = _kwhCtrl.text.trim();
    final prevRaw = _prevMeterCtrl.text.trim();
    final currRaw = _currMeterCtrl.text.trim();

    final kwh = kwhRaw.isNotEmpty ? double.tryParse(kwhRaw) : null;
    final prev = prevRaw.isNotEmpty ? double.tryParse(prevRaw) : null;
    final curr = currRaw.isNotEmpty ? double.tryParse(currRaw) : null;

    if (kwh == null && (prev == null || curr == null)) {
      setState(() => _formError =
          'Enter consumption kWh, or provide both previous and current meter readings.');
      return;
    }
    if (kwh != null && (!kwh.isFinite || kwh < 0)) {
      setState(() => _formError = 'kWh must be a non-negative number.');
      return;
    }
    if (prev != null && curr != null && curr < prev) {
      setState(() => _formError =
          'Current meter reading must be greater than or equal to previous reading.');
      return;
    }

    final payload = <String, dynamic>{
      'entryType': _entryType,
      'readingSource': _readingSource,
      'periodStart': _formatIsoLocal(_periodStart),
      'periodEnd': _formatIsoLocal(_periodEnd),
      if (kwh != null) 'consumptionKwh': kwh,
      if (prev != null) 'previousMeterReading': prev,
      if (curr != null) 'meterReading': curr,
      if (_meterIdCtrl.text.trim().isNotEmpty)
        'meterId': _meterIdCtrl.text.trim(),
      if (_notesCtrl.text.trim().isNotEmpty) 'notes': _notesCtrl.text.trim(),
    };

    final provider = context.read<HouseholdProvider>();
    final saved = await provider.addReading(widget.householdId, payload);
    if (!mounted) return;
    if (saved != null) {
      Navigator.of(context).pop();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
              'Saved ${saved.consumptionKwh.toStringAsFixed(2)} kWh reading.'),
          backgroundColor: AppTheme.primaryGreen,
        ),
      );
    } else {
      setState(() => _formError =
          provider.error ?? 'Failed to save electricity reading.');
    }
  }

  @override
  Widget build(BuildContext context) {
    final submitting = context.watch<HouseholdProvider>().isSubmitting;
    final bottomInset = MediaQuery.of(context).viewInsets.bottom;

    return Padding(
      padding: EdgeInsets.fromLTRB(20, 20, 20, 20 + bottomInset),
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Add Electricity Reading',
              style: TextStyle(
                fontSize: 18,
                fontWeight: FontWeight.w700,
                color: Colors.white,
              ),
            ),
            const SizedBox(height: 12),
            if (_formError != null)
              Container(
                margin: const EdgeInsets.only(bottom: 10),
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: AppTheme.primaryRed.withValues(alpha: 0.14),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Text(_formError!,
                    style: const TextStyle(color: Colors.white, fontSize: 12)),
              ),
            Row(
              children: [
                Expanded(
                  child: DropdownButtonFormField<String>(
                    initialValue: _entryType,
                    dropdownColor: AppTheme.cardDark,
                    decoration: const InputDecoration(labelText: 'Entry Type'),
                    items: const [
                      DropdownMenuItem(value: 'DAILY', child: Text('DAILY')),
                      DropdownMenuItem(
                          value: 'MONTHLY', child: Text('MONTHLY')),
                    ],
                    onChanged: (v) {
                      if (v != null) setState(() => _entryType = v);
                    },
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: DropdownButtonFormField<String>(
                    initialValue: _readingSource,
                    dropdownColor: AppTheme.cardDark,
                    decoration: const InputDecoration(labelText: 'Source'),
                    items: const [
                      DropdownMenuItem(value: 'MANUAL', child: Text('MANUAL')),
                      DropdownMenuItem(
                          value: 'SMART_METER', child: Text('SMART_METER')),
                    ],
                    onChanged: (v) {
                      if (v != null) setState(() => _readingSource = v);
                    },
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: () => _pickDate(true),
                    child: Text(
                      'Start: ${_formatIsoLocal(_periodStart).substring(0, 10)}',
                      style: const TextStyle(fontSize: 12),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: OutlinedButton(
                    onPressed: () => _pickDate(false),
                    child: Text(
                      'End: ${_formatIsoLocal(_periodEnd).substring(0, 10)}',
                      style: const TextStyle(fontSize: 12),
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _kwhCtrl,
              keyboardType:
                  const TextInputType.numberWithOptions(decimal: true),
              decoration: const InputDecoration(
                labelText: 'Consumption (kWh) — optional if meters given',
              ),
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _prevMeterCtrl,
                    keyboardType:
                        const TextInputType.numberWithOptions(decimal: true),
                    decoration:
                        const InputDecoration(labelText: 'Prev Meter Reading'),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: TextField(
                    controller: _currMeterCtrl,
                    keyboardType:
                        const TextInputType.numberWithOptions(decimal: true),
                    decoration:
                        const InputDecoration(labelText: 'Curr Meter Reading'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _meterIdCtrl,
              decoration:
                  const InputDecoration(labelText: 'Meter ID (optional)'),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _notesCtrl,
              decoration: const InputDecoration(labelText: 'Notes (optional)'),
            ),
            const SizedBox(height: 16),
            SizedBox(
              width: double.infinity,
              height: 48,
              child: ElevatedButton(
                onPressed: submitting ? null : _save,
                child: submitting
                    ? const SizedBox(
                        width: 20,
                        height: 20,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: AppTheme.backgroundDark,
                        ),
                      )
                    : const Text('Save Reading'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
