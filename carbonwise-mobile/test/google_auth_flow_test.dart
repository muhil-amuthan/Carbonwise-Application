import 'package:flutter_test/flutter_test.dart';
import 'package:carbonwise/providers/auth_provider.dart';
import 'package:carbonwise/repositories/auth_repository.dart';
import 'package:carbonwise/services/auth_service.dart';
import 'package:carbonwise/services/api_service.dart';
import 'package:carbonwise/services/google_auth_service.dart';

const identity = GoogleIdentity(idToken: 'mock-token', email: 'qa@example.invalid', name: 'Test User');
class FakeAuthRepository extends AuthRepository {
  bool missing = false;
  String? registrationRole;
  String? registrationEmail;
  FakeAuthRepository() : super(AuthService(ApiService(customBaseUrl: 'https://example.invalid')));
  Map<String, dynamic> get session => {'token':'test-session', 'userId':'id1', 'role':'INDUSTRIAL'};
  @override
  Future<Map<String, dynamic>> googleLogin(String idToken) async {
    expect(idToken, identity.idToken);
    if (missing) throw ApiException(statusCode: 404, message: 'Complete profile');
    return session;
  }
  @override
  Future<Map<String, dynamic>> registerGoogle(String name, String email, String idToken, String role, {required Map<String, dynamic> details}) async {
    expect(idToken, identity.idToken);
    expect(details['companyName'], 'Test Industry');
    registrationRole = role;
    registrationEmail = email;
    return session;
  }
}
void main() {
  test('existing Google account creates real app session', () async {
    final provider = AuthProvider(FakeAuthRepository(), googleSignIn: () async => identity);
    expect(await provider.googleLogin(), GoogleLoginResult.success);
    expect(provider.isAuthenticated, true);
    expect(provider.isGuestMode, false);
    expect(provider.user!.role, 'INDUSTRIAL');
    expect(provider.pendingGoogle, null);
  });
  test('new Google identity must select and complete a role profile', () async {
    final repo = FakeAuthRepository()..missing = true;
    final provider = AuthProvider(repo, googleSignIn: () async => identity);
    expect(await provider.googleLogin(), GoogleLoginResult.profileRequired);
    expect(provider.isAuthenticated, false);
    expect(provider.pendingGoogle!.email, identity.email);
    expect(await provider.registerGoogle('Test User', 'INDUSTRIAL', details: {'companyName': 'Test Industry'}), true);
    expect(repo.registrationRole, 'INDUSTRIAL');
    expect(repo.registrationEmail, identity.email);
    expect(provider.pendingGoogle, null);
    expect(provider.isAuthenticated, true);
  });
  test('cancelled Google chooser never creates a session', () async {
    final provider = AuthProvider(FakeAuthRepository(), googleSignIn: () async => null);
    expect(await provider.googleLogin(), GoogleLoginResult.cancelled);
    expect(provider.isAuthenticated, false);
    expect(provider.isLoading, false);
  });
}
