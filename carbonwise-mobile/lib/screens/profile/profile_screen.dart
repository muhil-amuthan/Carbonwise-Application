import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../providers/auth_provider.dart';
import '../../services/api_service.dart';

class ProfileScreen extends StatefulWidget {
  const ProfileScreen({super.key});

  @override
  State<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends State<ProfileScreen> {
  bool _isEditing = false;
  bool _isLoading = false;
  bool _isSaving = false;
  String? _error;

  late final TextEditingController _nameController;
  late final TextEditingController _phoneController;
  late final TextEditingController _cityController;

  String _email = '';
  String _role = '';
  bool _isVerified = false;

  @override
  void initState() {
    super.initState();
    final user = context.read<AuthProvider>().user;
    _nameController = TextEditingController(text: user?.name ?? '');
    _phoneController = TextEditingController(text: user?.phone ?? '');
    _cityController = TextEditingController(text: user?.city ?? '');
    _email = user?.email ?? '';
    _role = user?.role ?? '';
    _isVerified = user?.isVerified ?? false;

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (!context.read<AuthProvider>().isGuestMode) {
        _loadProfile();
      }
    });
  }

  @override
  void dispose() {
    _nameController.dispose();
    _phoneController.dispose();
    _cityController.dispose();
    super.dispose();
  }

  Future<void> _loadProfile() async {
    setState(() {
      _isLoading = true;
      _error = null;
    });
    try {
      final resp = await context.read<ApiService>().get('/api/user/profile');
      if (resp.data is Map && mounted) {
        final data = Map<String, dynamic>.from(resp.data as Map);
        setState(() {
          _nameController.text = data['name']?.toString() ?? '';
          _phoneController.text = data['phone']?.toString() ?? '';
          _cityController.text = data['city']?.toString() ?? '';
          _email = data['email']?.toString() ?? _email;
          _role = data['role']?.toString() ?? _role;
          _isVerified = data['isVerified'] == true;
        });
      }
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _isLoading = false);
    }
  }

  Future<void> _saveProfile() async {
    final name = _nameController.text.trim();
    if (name.isEmpty || name.length > 100) {
      setState(() => _error = 'Name must be between 1 and 100 characters.');
      return;
    }
    setState(() {
      _isSaving = true;
      _error = null;
    });
    try {
      final resp = await context.read<ApiService>().put(
        '/api/user/profile',
        data: {
          'name': name,
          'phone': _phoneController.text.trim(),
          'city': _cityController.text.trim(),
        },
      );
      if (resp.data is Map && mounted) {
        final data = Map<String, dynamic>.from(resp.data as Map);
        _nameController.text = data['name']?.toString() ?? name;
        _phoneController.text = data['phone']?.toString() ?? '';
        _cityController.text = data['city']?.toString() ?? '';
      }
      if (!mounted) return;
      setState(() => _isEditing = false);
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Profile saved to backend.'),
          backgroundColor: AppTheme.primaryGreen,
        ),
      );
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _isSaving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final auth = context.watch<AuthProvider>();

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Profile & Account'),
        actions: [
          if (!auth.isGuestMode)
            IconButton(
              icon: Icon(_isEditing ? Icons.check : Icons.edit_outlined,
                  color: AppTheme.primaryGreen),
              tooltip: _isEditing ? 'Save Changes' : 'Edit Profile',
              onPressed: _isSaving
                  ? null
                  : () {
                      if (_isEditing) {
                        _saveProfile();
                      } else {
                        setState(() => _isEditing = true);
                      }
                    },
            ),
        ],
      ),
      body: auth.isGuestMode
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Card(
                  child: Padding(
                    padding: const EdgeInsets.all(20),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const Icon(Icons.person_outline,
                            color: AppTheme.primaryYellow, size: 42),
                        const SizedBox(height: 10),
                        const Text(
                          'Demo / Guest Session',
                          style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w700,
                              color: Colors.white),
                        ),
                        const SizedBox(height: 6),
                        const Text(
                          'Sign in with a CarbonWise account to view or edit your backend profile.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: Colors.white70),
                        ),
                        const SizedBox(height: 14),
                        ElevatedButton(
                          onPressed: () {
                            auth.logout();
                            context.go('/login');
                          },
                          child: const Text('Go to Sign In'),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            )
          : RefreshIndicator(
              color: AppTheme.primaryGreen,
              onRefresh: _loadProfile,
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  if (_isLoading)
                    const LinearProgressIndicator(color: AppTheme.primaryGreen),
                  if (_error != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: AppTheme.primaryRed.withValues(alpha: 0.14),
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Text(_error!,
                          style: const TextStyle(color: Colors.white)),
                    ),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(18),
                      child: Column(
                        children: [
                          CircleAvatar(
                            radius: 34,
                            backgroundColor:
                                AppTheme.primaryGreen.withValues(alpha: 0.15),
                            child: Text(
                              _nameController.text.isNotEmpty
                                  ? _nameController.text[0].toUpperCase()
                                  : 'U',
                              style: const TextStyle(
                                fontSize: 24,
                                fontWeight: FontWeight.w800,
                                color: AppTheme.primaryGreen,
                              ),
                            ),
                          ),
                          const SizedBox(height: 10),
                          Text(
                            _nameController.text.isNotEmpty
                                ? _nameController.text
                                : 'Unnamed User',
                            style: const TextStyle(
                              fontSize: 18,
                              fontWeight: FontWeight.w700,
                              color: Colors.white,
                            ),
                          ),
                          const SizedBox(height: 4),
                          Text(_email.isNotEmpty ? _email : 'No email loaded',
                              style: const TextStyle(
                                  fontSize: 12, color: Colors.white60)),
                          const SizedBox(height: 8),
                          Wrap(
                            spacing: 8,
                            children: [
                              if (_role.isNotEmpty)
                                Chip(
                                  label: Text(_role,
                                      style: const TextStyle(fontSize: 11)),
                                ),
                              Chip(
                                label: Text(
                                  _isVerified ? 'VERIFIED' : 'UNVERIFIED',
                                  style: const TextStyle(fontSize: 11),
                                ),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 14),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const Text(
                            'ACCOUNT DETAILS',
                            style: TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w800,
                              color: Colors.white,
                            ),
                          ),
                          const SizedBox(height: 12),
                          TextField(
                            controller: _nameController,
                            enabled: _isEditing,
                            decoration:
                                const InputDecoration(labelText: 'Full Name'),
                          ),
                          const SizedBox(height: 10),
                          TextField(
                            controller: _phoneController,
                            enabled: _isEditing,
                            decoration:
                                const InputDecoration(labelText: 'Phone'),
                          ),
                          const SizedBox(height: 10),
                          TextField(
                            controller: _cityController,
                            enabled: _isEditing,
                            decoration:
                                const InputDecoration(labelText: 'City'),
                          ),
                          if (_isEditing) ...[
                            const SizedBox(height: 14),
                            Row(
                              children: [
                                Expanded(
                                  child: OutlinedButton(
                                    onPressed: _isSaving
                                        ? null
                                        : () {
                                            setState(() => _isEditing = false);
                                            _loadProfile();
                                          },
                                    child: const Text('Cancel'),
                                  ),
                                ),
                                const SizedBox(width: 10),
                                Expanded(
                                  child: ElevatedButton(
                                    onPressed: _isSaving ? null : _saveProfile,
                                    child: _isSaving
                                        ? const SizedBox(
                                            width: 18,
                                            height: 18,
                                            child: CircularProgressIndicator(
                                                strokeWidth: 2),
                                          )
                                        : const Text('Save'),
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 14),
                  OutlinedButton.icon(
                    style: OutlinedButton.styleFrom(
                      foregroundColor: AppTheme.primaryGreen,
                      side: const BorderSide(color: AppTheme.primaryGreen),
                      padding: const EdgeInsets.symmetric(vertical: 12),
                    ),
                    icon: const Icon(Icons.home_outlined, size: 18),
                    label: const Text('MANAGE HOUSEHOLDS & ELECTRICITY',
                        style: TextStyle(fontWeight: FontWeight.bold)),
                    onPressed: () => context.push('/households'),
                  ),
                  const SizedBox(height: 10),
                  OutlinedButton.icon(
                    style: OutlinedButton.styleFrom(
                      foregroundColor: AppTheme.primaryCyan,
                      side: const BorderSide(color: AppTheme.primaryCyan),
                      padding: const EdgeInsets.symmetric(vertical: 12),
                    ),
                    icon: const Icon(Icons.public, size: 18),
                    label: const Text('GRID, WEATHER & RENEWABLES',
                        style: TextStyle(fontWeight: FontWeight.bold)),
                    onPressed: () => context.push('/providers'),
                  ),
                  const SizedBox(height: 16),
                  SizedBox(
                    height: 48,
                    child: OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(
                        side: const BorderSide(color: Colors.redAccent),
                      ),
                      icon: const Icon(Icons.logout, color: Colors.redAccent),
                      label: const Text(
                        'LOGOUT',
                        style: TextStyle(
                            color: Colors.redAccent,
                            fontWeight: FontWeight.bold),
                      ),
                      onPressed: () {
                        auth.logout();
                        context.go('/login');
                      },
                    ),
                  ),
                ],
              ),
            ),
    );
  }
}
