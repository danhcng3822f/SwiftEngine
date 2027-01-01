"""Read one Swift Test sign-in attempt from UID-filtered logcat on stdin."""
import sys

started = passed = False
for line in sys.stdin:
    if '[CheckinApiStub] startCheckinAndGetCheckinResult' in line:
        if started:
            print('INCONCLUSIVE: multiple Checkin attempts', file=sys.stderr)
            sys.exit(2)
        started = True
    if not started:
        continue
    if any(marker in line for marker in ('Checkin timed out', 'checkinResult=false',
                                         'setCheckinResult done with result=false', 'FATAL EXCEPTION')):
        sys.exit('FAIL: Checkin failed or the app crashed')
    if 'setCheckinResult done with result=true' in line or 'checkinResult=true' in line:
        passed = True
if not passed:
    print('INCONCLUSIVE: no successful Checkin result', file=sys.stderr)
    sys.exit(2)
print('Checkin passed; verify the Google sign-in screen separately.')
