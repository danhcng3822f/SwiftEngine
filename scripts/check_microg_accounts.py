"""Read one trial: Swift Test logcat, its system kill events and public UI labels."""
import sys

settings = opened = False
for line in sys.stdin:
    if ('Cursor for query content://org.microg.gms.microg.settings/auth' in line
            or 'FATAL EXCEPTION:' in line or 'Sync transaction while frozen' in line):
        sys.exit('FAIL: provider process killed or microG crashed')
    if 'mCurrentFocus=' in line:
        settings = 'org.microg.gms/org.microg.gms.ui.SettingsActivity' in line
        opened = False
    if settings and line.strip().lower() in ('thêm tài khoản', 'thêm tài khoản google', 'add account', 'add google account'):
        opened = True
if not opened:
    print('INCONCLUSIVE: no microG add-account control', file=sys.stderr)
    sys.exit(2)
print('Account panel opened; authentication not verified.')
