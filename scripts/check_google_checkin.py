"""Read one Swift Test sign-in attempt from UID-filtered logcat on stdin."""
import sys

started = passed = False
for line in sys.stdin:
    if '[CheckinApiStub] startCheckinAndGetCheckinResult' in line:
        started = True
    if not started:
        continue
    if 'Checkin timed out' in line or 'checkinResult=false' in line or 'FATAL EXCEPTION' in line:
        sys.exit('FAIL: ' + line.split(' [CONTEXT')[0][:170])
    if 'setCheckinResult done with result=true' in line or 'checkinResult=true' in line:
        passed = True
if not passed:
    sys.exit('INCONCLUSIVE: no successful Checkin result')
print('Checkin passed; verify the Google sign-in screen separately.')
