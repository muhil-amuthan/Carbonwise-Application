import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../models/provider_data_models.dart';
import '../../providers/external_data_provider.dart';

class GridWeatherScreen extends StatefulWidget {
  const GridWeatherScreen({super.key});

  @override
  State<GridWeatherScreen> createState() => _GridWeatherScreenState();
}

class _GridWeatherScreenState extends State<GridWeatherScreen> {
  final _regionCtrl = TextEditingController(text: 'IN_NATIONAL_GRID_PROXY');

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      context.read<ExternalDataProvider>().loadAll(region: _regionCtrl.text.trim());
    });
  }

  @override
  void dispose() {
    _regionCtrl.dispose();
    super.dispose();
  }

  Future<void> _refresh() {
    final region = _regionCtrl.text.trim().isEmpty
        ? 'IN_NATIONAL_GRID_PROXY'
        : _regionCtrl.text.trim();
    return context.read<ExternalDataProvider>().loadAll(region: region);
  }

  Color _classificationColor(String cls, bool stale) {
    if (stale) return AppTheme.primaryYellow;
    switch (cls.toUpperCase()) {
      case 'MEASURED':
        return AppTheme.primaryGreen;
      case 'ESTIMATED':
      case 'PREDICTED':
      case 'FORECAST':
        return AppTheme.primaryCyan;
      default:
        return AppTheme.primaryRed;
    }
  }

  Widget _badge(String text, Color color) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.14),
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: color.withValues(alpha: 0.4)),
      ),
      child: Text(
        text,
        style: TextStyle(fontSize: 10, fontWeight: FontWeight.w700, color: color),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final p = context.watch<ExternalDataProvider>();

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Grid, Weather & Renewables'),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh),
            onPressed: p.isLoading ? null : _refresh,
          ),
        ],
      ),
      body: RefreshIndicator(
        color: AppTheme.primaryGreen,
        onRefresh: _refresh,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _regionCtrl,
                    decoration: const InputDecoration(
                      labelText: 'Grid Region / Zone',
                      isDense: true,
                    ),
                    onSubmitted: (_) => _refresh(),
                  ),
                ),
                const SizedBox(width: 8),
                ElevatedButton(
                  onPressed: p.isLoading ? null : _refresh,
                  child: const Text('Load'),
                ),
              ],
            ),
            const SizedBox(height: 14),
            if (p.isLoading && p.grid == null)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 40),
                child: Center(
                  child: CircularProgressIndicator(color: AppTheme.primaryGreen),
                ),
              )
            else if (p.error != null && p.grid == null)
              _buildErrorCard(p.error!, p.isOffline)
            else ...[
              if (p.grid != null) _buildGridCard(p.grid!),
              const SizedBox(height: 12),
              if (p.weather != null) _buildWeatherCard(p.weather!),
              const SizedBox(height: 12),
              if (p.renewable != null) _buildRenewableCard(p.renewable!),
              const SizedBox(height: 16),
              const Text(
                'PROVIDER HEALTH',
                style: TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w800,
                  letterSpacing: 0.8,
                  color: Colors.white,
                ),
              ),
              const SizedBox(height: 8),
              if (p.statuses.isEmpty)
                const Text('No provider status records returned.',
                    style: TextStyle(color: Colors.white60))
              else
                ...p.statuses.map(_buildStatusCard),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildErrorCard(String message, bool isOffline) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          children: [
            Icon(
              isOffline ? Icons.cloud_off : Icons.error_outline,
              color: AppTheme.primaryRed,
              size: 40,
            ),
            const SizedBox(height: 10),
            Text(
              isOffline ? 'Offline / Backend Unreachable' : 'Error Loading Feeds',
              style: const TextStyle(
                color: Colors.white,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 6),
            Text(message,
                textAlign: TextAlign.center,
                style: const TextStyle(color: Colors.white70)),
            const SizedBox(height: 12),
            ElevatedButton(onPressed: _refresh, child: const Text('Retry')),
          ],
        ),
      ),
    );
  }

  Widget _buildGridCard(GridObservationModel g) {
    final c = _classificationColor(g.classification, g.stale);
    final label = g.stale ? '${g.classification} (STALE)' : g.classification;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                const Text('Grid Carbon Intensity',
                    style: TextStyle(
                        color: Colors.white, fontWeight: FontWeight.w700)),
                _badge(label, c),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              g.intensityGco2ePerKwh != null
                  ? '${g.intensityGco2ePerKwh!.toStringAsFixed(1)} gCO₂e/kWh'
                  : 'Unavailable',
              style: TextStyle(
                  fontSize: 24, fontWeight: FontWeight.w800, color: c),
            ),
            const SizedBox(height: 4),
            Text(
              'Source: ${g.provider} • Region: ${g.region}',
              style: const TextStyle(fontSize: 11, color: Colors.white70),
            ),
            if (g.observedAt != null)
              Text('Updated: ${g.observedAt}',
                  style: const TextStyle(fontSize: 11, color: Colors.white60)),
            if (g.limitation != null && g.limitation!.isNotEmpty) ...[
              const SizedBox(height: 6),
              Text(g.limitation!,
                  style: const TextStyle(
                      fontSize: 11, color: AppTheme.primaryYellow)),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildWeatherCard(WeatherObservationModel w) {
    final c = _classificationColor(w.classification, w.stale);
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                const Text('Weather Intelligence',
                    style: TextStyle(
                        color: Colors.white, fontWeight: FontWeight.w700)),
                _badge(w.stale ? '${w.classification} (STALE)' : w.classification, c),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              w.temperatureC != null
                  ? '${w.temperatureC!.toStringAsFixed(1)} °C'
                  : 'Unavailable',
              style: TextStyle(
                  fontSize: 24, fontWeight: FontWeight.w800, color: c),
            ),
            const SizedBox(height: 4),
            Text(
              'Humidity: ${w.humidityPercent?.toStringAsFixed(0) ?? 'N/A'}% • Wind: ${w.windSpeedMs?.toStringAsFixed(1) ?? 'N/A'} m/s • Clouds: ${w.cloudCoveragePercent?.toStringAsFixed(0) ?? 'N/A'}%',
              style: const TextStyle(fontSize: 11, color: Colors.white70),
            ),
            if (w.weatherDescription != null)
              Text('Condition: ${w.weatherDescription}',
                  style: const TextStyle(fontSize: 11, color: Colors.white70)),
            Text('Source: ${w.provider}',
                style: const TextStyle(fontSize: 11, color: Colors.white60)),
            if (w.limitation != null && w.limitation!.isNotEmpty) ...[
              const SizedBox(height: 6),
              Text(w.limitation!,
                  style: const TextStyle(
                      fontSize: 11, color: AppTheme.primaryYellow)),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildRenewableCard(RenewableSnapshotModel r) {
    final c = _classificationColor(r.classification, r.stale);
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                const Text('Renewable Energy Mix',
                    style: TextStyle(
                        color: Colors.white, fontWeight: FontWeight.w700)),
                _badge(r.stale ? '${r.classification} (STALE)' : r.classification, c),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              r.renewablePercent != null
                  ? '${r.renewablePercent!.toStringAsFixed(1)}%'
                  : 'Unavailable',
              style: TextStyle(
                  fontSize: 24, fontWeight: FontWeight.w800, color: c),
            ),
            const SizedBox(height: 4),
            Text(
              'Solar: ${r.solarPercent?.toStringAsFixed(1) ?? 'N/A'}% • Wind: ${r.windPercent?.toStringAsFixed(1) ?? 'N/A'}% • Hydro: ${r.hydroPercent?.toStringAsFixed(1) ?? 'N/A'}%',
              style: const TextStyle(fontSize: 11, color: Colors.white70),
            ),
            Text('Source: ${r.provider}',
                style: const TextStyle(fontSize: 11, color: Colors.white60)),
            if (r.limitation != null && r.limitation!.isNotEmpty) ...[
              const SizedBox(height: 6),
              Text(r.limitation!,
                  style: const TextStyle(
                      fontSize: 11, color: AppTheme.primaryYellow)),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildStatusCard(ProviderStatusModel s) {
    final color = s.status == 'HEALTHY'
        ? AppTheme.primaryGreen
        : (s.status == 'DISABLED'
            ? Colors.white54
            : (s.status == 'UNCONFIGURED' || s.status == 'DEGRADED'
                ? AppTheme.primaryYellow
                : AppTheme.primaryRed));
    return Card(
      margin: const EdgeInsets.only(bottom: 8),
      child: ListTile(
        title: Text(
          '${s.displayName}${s.preferred ? ' ★' : ''}',
          style: const TextStyle(
              fontSize: 13, fontWeight: FontWeight.w700, color: Colors.white),
        ),
        subtitle: Text(
          '${s.category} • Creds: ${s.credentialConfigured ? s.credentialSource : 'MISSING'}${s.lastErrorMessage != null ? '\n${s.lastErrorMessage}' : ''}',
          style: const TextStyle(fontSize: 11, color: Colors.white60),
        ),
        trailing: _badge(s.status, color),
      ),
    );
  }
}
