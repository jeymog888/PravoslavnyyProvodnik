from pathlib import Path
import importlib.util
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("contract", Path(__file__).resolve().parents[1] / "release_contract.py")
contract = importlib.util.module_from_spec(spec)
spec.loader.exec_module(contract)


class Checklist(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        (self.root / "GOALS.md").write_text("| G1 | Acceptance |\n", encoding="utf-8")
        (self.root / "proof.md").write_text("Example evidence", encoding="utf-8")
        self.plan = self.root / "PLANS.md"
        self.row = "| G1 | B2 | Scope | [Details](proof.md) | VERIFIED |\n"
        self.stages = "".join(f"| E{i} | Review | VERIFIED |\n" for i in range(10))

    def check_plan(self, plan, ready=True):
        self.plan.write_text(plan, encoding="utf-8")
        before = self.plan.read_bytes()
        first = contract.audit(self.root, ready)
        self.assertEqual(first, contract.audit(self.root, ready))
        self.assertEqual(before, self.plan.read_bytes())
        return first[1]

    def test_complete_plan_is_read_only(self):
        self.assertEqual([], self.check_plan(self.row + self.stages))

    def test_missing_duplicate_unknown_and_incomplete_entries(self):
        for plan in [self.row, self.stages, self.row * 2 + self.stages,
                     self.row.replace("G1", "G3") + self.stages,
                     self.row.replace("VERIFIED", "DONE") + self.stages]:
            self.assertTrue(self.check_plan(plan, ready=False))
        plan = self.row.replace("VERIFIED", "VERIFYING") + self.stages
        self.assertEqual([], self.check_plan(plan, ready=False))
        self.assertTrue(self.check_plan(plan))

    def test_proof_must_be_a_file_in_the_project(self):
        for name in ["missing.md", ".", "../proof.md", ""]:
            self.assertTrue(self.check_plan(self.row.replace("proof.md", name) + self.stages))
        (self.root / "proof.md").write_bytes(b"")
        self.assertTrue(self.check_plan(self.row + self.stages))
