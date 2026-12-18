"use client";

/**
 * Client host for the M2 anonymous setup flow (Issue #10).
 *
 * Owns the SetupFlow instance in React state and wires it to the browser
 * dependency adapter over the Issue #9 boundary. All candidate content lives
 * in the flow's in-memory state only; this component never touches storage,
 * fetch, media APIs, or the console, and never renders raw server bodies.
 */

import { useEffect, useMemo, useState } from "react";
import {
  createSetupFlow,
  initialSetupState,
  type SetupState,
} from "../lib/setup-flow";
import { createBrowserSetupFlowDeps } from "../lib/setup-flow-browser";
import { SetupFlowView, type SetupFlowActions } from "./setup-flow-view";

export default function SetupFlow() {
  const [state, setState] = useState<SetupState>(() => initialSetupState());

  const flow = useMemo(() => createSetupFlow(createBrowserSetupFlowDeps()), []);

  useEffect(() => {
    // Keep the React state mirror in sync with the machine for the lifetime
    // of the component; the machine is the single source of truth.
    return flow.subscribe(setState);
  }, [flow]);

  const actions: SetupFlowActions = useMemo(
    () => ({
      updateForm: (patch) => flow.updateForm(patch),
      submit: () => flow.submit(),
      retryCreate: () => flow.retryCreate(),
      saveDraft: () => flow.saveDraft(),
      prepare: () => flow.prepare(),
      deleteSession: () => flow.deleteSession(),
      resync: () => flow.resync(),
    }),
    [flow],
  );

  if (!state) {
    return null;
  }

  return <SetupFlowView state={state} actions={actions} />;
}
