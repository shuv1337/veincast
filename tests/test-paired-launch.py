import importlib.util
import unittest
from unittest.mock import patch
from pathlib import Path

spec = importlib.util.spec_from_file_location("paired", Path(__file__).resolve().parents[1] / "tools" / "paired-launch.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class ResolverTests(unittest.TestCase):
    cfg = {"instance": "adb-tvfixture-AaB", "ip": "192.0.2.10"}
    ip = "192.0.2.10:43667"
    alias = "adb-tvfixture-AaB (2)._adb-tls-connect._tcp"
    other = "192.0.2.11:5555"

    def test_authorized_only(self):
        text = f"List of devices attached\n{self.ip} device model:Example_TV\n{self.other} unauthorized\nfoo offline\n"
        self.assertEqual(m.devices(text), {self.ip: "Example TV"})

    def test_alias_deduplicated(self):
        ds = m.devices(f"{self.ip} device model:TV\n{self.alias} device model:TV\n{self.other} device")
        md = m.mdns(f"adb-tvfixture-AaB (2)\t_adb-tls-connect._tcp\t{self.ip}\nadb-tvfixture-AaB\t_adb-tls-connect._tcp\t192.0.2.10:44635")
        ep, serials = m.resolve_den(self.cfg, ds, md)
        self.assertEqual(ep, self.ip)
        self.assertEqual(serials, {self.ip, self.alias})
        self.assertEqual(m.serial_choice(serials, ep), self.ip)

    def test_alias_only(self):
        self.assertEqual(m.resolve_den(self.cfg, {self.alias: "TV"}, {self.alias: {self.ip}}),
                         (self.ip, {self.alias}))

    def test_ambiguous_endpoints_refused(self):
        second = "192.0.2.10:44635"
        second_alias = "adb-tvfixture-AaB._adb-tls-connect._tcp"
        with self.assertRaises(m.LaunchError):
            m.resolve_den(self.cfg, {self.ip: "TV", second: "TV"}, {self.alias: {self.ip}, second_alias: {second}})

    def test_offline_or_wrong_identity_refused(self):
        for ds, md in [({self.other: "Other TV"}, {self.alias: {self.ip}}),
                       ({self.ip: "TV"}, {}),
                       ({self.ip: "TV"}, {"adb-other._adb-tls-connect._tcp": {self.ip}})]:
            with self.assertRaises(m.LaunchError):
                m.resolve_den(self.cfg, ds, md)

    def test_moved_identity_refused(self):
        with self.assertRaises(m.LaunchError):
            m.resolve_den(self.cfg, {self.other: "TV"}, {self.alias: {self.other}})

    def test_existing_session_focuses_exact_pid_only(self):
        clients = '[{"pid":123,"address":"0x123"},{"pid":456,"address":"0x456"}]'
        with patch.object(m, "own_processes", return_value=[(123, self.ip), (456, self.other)]), \
             patch.object(m, "output", return_value=clients), \
             patch.object(m.subprocess, "run") as run:
            self.assertTrue(m.existing_session({self.ip}, False))
            run.assert_called_once_with(["hyprctl", "dispatch", "focuswindow", "address:0x123"],
                                        check=True, capture_output=True, timeout=5)

    def test_unknown_running_session_fails_closed(self):
        with patch.object(m, "own_processes", return_value=[(123, None)]):
            with self.assertRaises(m.LaunchError):
                m.existing_session({self.ip}, False)

    def test_actual_flags_are_explicit_and_no_connect(self):
        cmd = m.argv(self.ip, True, "/fixture/veincast")
        self.assertEqual(cmd[:3], ["/fixture/veincast", "-s", self.ip])
        for flag in ("--tv", "--no-audio", "--no-clipboard-autosync", "--max-size", "--max-fps"):
            self.assertIn(flag, cmd)
        self.assertNotIn("--tcpip", cmd)
        self.assertNotIn("--tv", m.argv(self.other, False, "/fixture/veincast"))

if __name__ == "__main__":
    unittest.main()
