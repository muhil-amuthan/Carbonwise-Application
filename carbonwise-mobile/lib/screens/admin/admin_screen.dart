import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../providers/auth_provider.dart';
import '../../providers/external_data_provider.dart';
import '../../services/api_service.dart';

class AdminScreen extends StatefulWidget {
  const AdminScreen({super.key});

  @override
  State<AdminScreen> createState() => _AdminScreenState();
}

class _AdminScreenState extends State<AdminScreen> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      context.read<ExternalDataProvider>().loadStatusesOnly();
    });
  }

  @override
  Widget build(BuildContext context) {
    final data = context.watch<ExternalDataProvider>();
    final auth = context.watch<AuthProvider>();
    final isSysAdmin = auth.user?.role.toUpperCase() == 'SYSTEM_ADMIN' && !auth.isGuestMode;

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Admin Panel'),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh),
            onPressed: data.isLoading ? null : data.loadStatusesOnly,
          ),
        ],
      ),
      body: RefreshIndicator(
        color: AppTheme.primaryGreen,
        onRefresh: data.loadStatusesOnly,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            if (data.error != null)
              Container(
                margin: const EdgeInsets.only(bottom: 12),
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppTheme.primaryRed.withValues(alpha: 0.14),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Text(data.error!, style: const TextStyle(color: Colors.white)),
              ),
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                const Text(
                  'DATA PROVIDERS',
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.8,
                    color: Colors.white,
                  ),
                ),
                TextButton(
                  onPressed: () => context.push('/providers'),
                  child: const Text('Open Feeds ›'),
                ),
              ],
            ),
            if (!isSysAdmin)
              const Padding(
                padding: EdgeInsets.only(bottom: 8),
                child: Text(
                  'Read-only health view. Sign in as SYSTEM_ADMIN to enable, prefer, or sync providers.',
                  style: TextStyle(fontSize: 11, color: AppTheme.primaryYellow),
                ),
              ),
            if (data.isLoading && data.statuses.isEmpty)
              const Padding(
                padding: EdgeInsets.all(20),
                child: Center(
                  child: CircularProgressIndicator(color: AppTheme.primaryGreen),
                ),
              )
            else if (data.statuses.isEmpty)
              const Card(
                child: Padding(
                  padding: EdgeInsets.all(16),
                  child: Text('No provider status records available.',
                      style: TextStyle(color: Colors.white70)),
                ),
              )
            else
              ...data.statuses.map((p) => Card(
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
                                  '${p.displayName}${p.preferred ? ' ★' : ''}',
                                  style: const TextStyle(
                                      color: Colors.white,
                                      fontWeight: FontWeight.w700),
                                ),
                              ),
                              Text(
                                p.status,
                                style: TextStyle(
                                  fontSize: 11,
                                  fontWeight: FontWeight.bold,
                                  color: p.status == 'HEALTHY'
                                      ? AppTheme.primaryGreen
                                      : (p.status == 'UNCONFIGURED' ||
                                              p.status == 'DEGRADED'
                                          ? AppTheme.primaryYellow
                                          : AppTheme.primaryRed),
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 4),
                          Text(
                            '${p.category} • Creds: ${p.credentialConfigured ? p.credentialSource : 'MISSING'} • Last OK: ${p.lastSuccessAt ?? 'Never'}',
                            style: const TextStyle(
                                fontSize: 11, color: Colors.white60),
                          ),
                          if (p.lastErrorMessage != null) ...[
                            const SizedBox(height: 4),
                            Text(
                              p.lastErrorMessage!,
                              style: const TextStyle(
                                  fontSize: 11, color: AppTheme.primaryRed),
                            ),
                          ],
                          if (isSysAdmin) ...[
                            const SizedBox(height: 8),
                            Wrap(
                              spacing: 8,
                              children: [
                                OutlinedButton(
                                  onPressed: data.isMutating
                                      ? null
                                      : () => data.toggleProvider(
                                          p.providerKey, !p.enabled),
                                  child: Text(p.enabled ? 'Disable' : 'Enable',
                                      style: const TextStyle(fontSize: 11)),
                                ),
                                OutlinedButton(
                                  onPressed: data.isMutating
                                      ? null
                                      : () => data.setPreferred(p.providerKey),
                                  child: const Text('Set Preferred',
                                      style: TextStyle(fontSize: 11)),
                                ),
                                ElevatedButton(
                                  onPressed: data.isMutating
                                      ? null
                                      : () => data.syncProvider(p.providerKey),
                                  child: const Text('Sync Now',
                                      style: TextStyle(fontSize: 11)),
                                ),
                              ],
                            ),
                          ],
                        ],
                      ),
                    ),
                  )),
            const SizedBox(height: 16),
            const Text(
              'PLATFORM MODULES',
              style: TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w800,
                letterSpacing: 0.8,
                color: Colors.white,
              ),
            ),
            const SizedBox(height: 8),
            GridView.count(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              crossAxisCount: 2,
              crossAxisSpacing: 10,
              mainAxisSpacing: 10,
              childAspectRatio: 1.5,
              children: [
                _ModuleTile(
                  'Users',
                  Icons.people,
                  AppTheme.primaryGreen,
                  onTap: () => _openAdminListSheet(
                      'Registered Users', '/api/admin/users', 'email', isSysAdmin),
                ),
                _ModuleTile(
                  'Cities',
                  Icons.location_city,
                  AppTheme.primaryCyan,
                  onTap: () => _openAdminListSheet(
                      'Cities', '/api/admin/cities', 'state', isSysAdmin),
                ),
                _ModuleTile(
                  'Sensors',
                  Icons.sensors,
                  AppTheme.primaryYellow,
                  onTap: () => _openAdminListSheet(
                      'Sensors', '/api/admin/sensors', 'type', isSysAdmin),
                ),
                _ModuleTile(
                  'Households',
                  Icons.home_outlined,
                  AppTheme.primaryGreen,
                  onTap: () => context.push('/households'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _openAdminListSheet(
    String title,
    String endpoint,
    String subtitleKey,
    bool isSysAdmin,
  ) async {
    if (!isSysAdmin) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('SYSTEM_ADMIN role required to view this module.'),
          backgroundColor: AppTheme.primaryYellow,
        ),
      );
      return;
    }
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: AppTheme.surfaceDark,
      builder: (ctx) => FutureBuilder(
        future: context.read<ApiService>().get(endpoint),
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const SizedBox(
              height: 180,
              child: Center(
                child: CircularProgressIndicator(color: AppTheme.primaryGreen),
              ),
            );
          }
          if (snapshot.hasError) {
            return Padding(
              padding: const EdgeInsets.all(20),
              child: Text('Error loading $title: ${snapshot.error}',
                  style: const TextStyle(color: AppTheme.primaryRed)),
            );
          }
          final rows = snapshot.data?.data is List
              ? (snapshot.data!.data as List).whereType<Map>().toList()
              : <Map>[];
          return ListView(
            padding: const EdgeInsets.all(16),
            shrinkWrap: true,
            children: [
              Text('$title (${rows.length})',
                  style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: Colors.white)),
              const SizedBox(height: 10),
              if (rows.isEmpty)
                const Text('No records found.',
                    style: TextStyle(color: Colors.white60))
              else
                ...rows.map((r) => ListTile(
                      dense: true,
                      title: Text(r['name']?.toString() ?? r['id']?.toString() ?? 'Item',
                          style: const TextStyle(color: Colors.white)),
                      subtitle: Text(r[subtitleKey]?.toString() ?? '',
                          style: const TextStyle(color: Colors.white60)),
                    )),
            ],
          );
        },
      ),
    );
  }
}

class _ModuleTile extends StatelessWidget {
  final String title;
  final IconData icon;
  final Color color;
  final VoidCallback? onTap;

  const _ModuleTile(this.title, this.icon, this.color, {this.onTap});

  @override
  Widget build(BuildContext context) {
    return Card(
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: onTap,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(icon, color: color, size: 26),
            const SizedBox(height: 6),
            Text(title,
                style: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: Colors.white)),
          ],
        ),
      ),
    );
  }
}
