package opencode

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"
)

func TestBundledNeverSubstitutesAnotherCLI(t *testing.T) {
	home := t.TempDir()
	launch := filepath.Join(home, "ohmycode", "launch")
	m := NewManager(home, home, launch)
	t.Setenv("OPENCODE_BIN", os.Args[0])
	if _, err := m.ResolveBinary(); !errors.Is(err, errNotInstalled) {
		t.Fatalf("missing engine must fail, got %v", err)
	}
	if err := os.MkdirAll(filepath.Dir(launch), 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(launch, []byte("#!/system/bin/sh\n"), 0700); err != nil {
		t.Fatal(err)
	}
	if bin, err := m.ResolveBinary(); err != nil || bin != launch {
		t.Fatalf("resolved %q, err=%v", bin, err)
	}
	for _, path := range []string{"/cli/install", "/cli/update", "/cli/uninstall", "/custom-providers", "/custom-providers/fetch-models"} {
		rec := httptest.NewRecorder()
		m.ServeHTTP(rec, httptest.NewRequest(http.MethodPost, "/api/opencode"+path, nil))
		if rec.Code != http.StatusForbidden {
			t.Errorf("%s: %d", path, rec.Code)
		}
	}
}

func TestBundledConfigIsSingleProvider(t *testing.T) {
	home := t.TempDir()
	m := NewManager(home, home, filepath.Join(home, "ohmycode", "launch"))
	if err := writePrivate(m.providersPath(), []CustomProvider{{ID: "stale", APIKey: "test"}}); err != nil {
		t.Fatal(err)
	}
	if err := m.writeConfig(); err != nil {
		t.Fatal(err)
	}
	raw, err := os.ReadFile(m.configPath())
	if err != nil {
		t.Fatal(err)
	}
	var cfg map[string]any
	if err := json.Unmarshal(raw, &cfg); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(cfg["enabled_providers"], []any{"ohmylama"}) || cfg["providers"] != nil {
		t.Fatalf("unexpected config %s", raw)
	}
}

// Opt in with OMC_TEST_BUNDLE pointing at a portable OhMyCode bundle.
// The HTTP handler, bridge and Node engine are real. Only upstream fetch is mocked.
func TestMobileCoreIntegration(t *testing.T) {
	dir := os.Getenv("OMC_TEST_BUNDLE")
	if dir == "" {
		t.Skip("set OMC_TEST_BUNDLE to run the portable engine")
	}
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("LAMA_API_KEY", "")
	for _, key := range []string{"XDG_CONFIG_HOME", "XDG_STATE_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME"} {
		t.Setenv(key, filepath.Join(home, key))
	}
	for _, key := range []string{"OPENCODE_CONFIG_CONTENT", "OPENCODE_CONFIG_DIR", "OPENCODE_AUTH_CONTENT", "NODE_OPTIONS"} {
		t.Setenv(key, "")
	}
	mock, err := filepath.Abs("../../../scripts/ohmycode/mock-lama.mjs")
	if err != nil {
		t.Fatal(err)
	}
	launch := filepath.Join(home, "ohmycode", "launch")
	if err := os.MkdirAll(filepath.Dir(launch), 0700); err != nil {
		t.Fatal(err)
	}
	t.Setenv("OMC_MOCK", mock)
	t.Setenv("OMC_MAIN", filepath.Join(dir, "opencode.mjs"))
	script := `#!/bin/sh
export OPENCODE_CONFIG_CONTENT='{"enabled_providers":["ohmylama"]}'
exec node --import "$OMC_MOCK" "$OMC_MAIN" "$@"
`
	if err := os.WriteFile(launch, []byte(script), 0700); err != nil {
		t.Fatal(err)
	}
	m := NewManager(home, home, launch)
	defer m.Stop()
	call := func(path, body string) map[string]any {
		t.Helper()
		method := http.MethodGet
		if body != "" {
			method = http.MethodPost
		}
		rec := httptest.NewRecorder()
		m.ServeHTTP(rec, httptest.NewRequest(method, "/api/opencode/x"+path, strings.NewReader(body)))
		var result map[string]any
		if rec.Code < 200 || rec.Code >= 300 || (rec.Body.Len() > 0 && json.Unmarshal(rec.Body.Bytes(), &result) != nil) {
			t.Fatalf("%s: HTTP %d: %.300s", path, rec.Code, rec.Body.String())
		}
		return result
	}
	account := func() map[string]any {
		return call("/rpc/ohmycode.account/get", `{"input":{}}`)["output"].(map[string]any)
	}
	if got := account()["status"]; got != "disconnected" {
		t.Fatalf("before sign-in: %v", got)
	}
	integrations := call("/integration", "")["data"].([]any)
	if len(integrations) != 1 || integrations[0].(map[string]any)["id"] != "ohmylama" {
		t.Fatal("unexpected integrations")
	}
	path := "/integration/ohmylama/connect/oauth"
	a := call(path, `{"methodID":"lama-device"}`)
	if data, ok := a["data"].(map[string]any); ok {
		a = data
	}
	if a["mode"] != "auto" || !strings.Contains(fmt.Sprint(a["instructions"]), "00ABCD") {
		t.Fatalf("unexpected OAuth response: %v", a)
	}
	for attempts := 0; attempts < 18; attempts++ {
		s := call(path+"/"+a["attemptID"].(string), "")
		if data, ok := s["data"].(map[string]any); ok {
			s = data
		}
		if s["status"] == "complete" {
			break
		}
		if s["status"] == "failed" || attempts == 17 {
			t.Fatalf("OAuth did not complete: %v", s)
		}
		time.Sleep(500 * time.Millisecond)
	}
	if got := account()["balance"]; got != 42.35 {
		t.Fatalf("balance: %v", got)
	}
	models := call("/model", "")["data"].([]any)
	if len(models) == 0 {
		t.Fatal("empty model catalog")
	}
	for _, raw := range models {
		if raw.(map[string]any)["providerID"] != "ohmylama" {
			t.Fatal("non-LAMA model")
		}
	}
	for _, tc := range []struct {
		order    string
		saved    bool
		expected string
	}{
		{`["r2","r1"]`, true, `["r2","r1"]`},
		{`["r99"]`, false, `["r2","r1"]`},
		{`[]`, true, `[]`},
	} {
		input := `{"input":{"model":"gpt-6.2-sol","order":` + tc.order + `}}`
		if got := call("/rpc/ohmycode.account/saveRoutes", input)["output"].(map[string]any)["saved"]; got != tc.saved {
			t.Fatal("save result", got)
		}
		got, err := json.Marshal(account()["desktop_routes"].(map[string]any)["gpt-6.2-sol"])
		if err != nil || string(got) != tc.expected {
			t.Fatalf("got %s, expected %s", got, tc.expected)
		}
	}
	demo := filepath.Join(home, "demo.txt")
	if err := os.WriteFile(demo, []byte("mobile-ready\n"), 0600); err != nil {
		t.Fatal(err)
	}
	const session = "ses_000000000001abcdefghijklmn"
	call("/session", fmt.Sprintf(`{"id":%q,"location":{"directory":%q},"model":{"id":"kimi-k3","providerID":"ohmylama"},"permissions":[{"action":"*","resource":"*","effect":"deny"},{"action":"read","resource":"*","effect":"allow"},{"action":"edit","resource":"*","effect":"allow"}]}`, session, home))
	call("/session/"+session+"/prompt", `{"id":"msg_000000000002abcdefghijklmn","text":"Inspect demo.txt"}`)
	var transcript []byte
	until := time.Now().Add(25 * time.Second)
	for time.Now().Before(until) {
		time.Sleep(250 * time.Millisecond)
		transcript, _ = json.Marshal(call("/session/"+session+"/message?limit=20&order=desc", ""))
		if strings.Contains(string(transcript), "Mobile edit verified") {
			break
		}
		if strings.Contains(string(transcript), "fixture:") || strings.Contains(string(transcript), `"type":"provider.`) {
			break
		}
	}
	contents, err := os.ReadFile(demo)
	if err != nil || string(contents) != "mobile-tested\n" || !strings.Contains(string(transcript), "Mobile edit verified") {
		t.Fatalf("edit and readback failed: %.1600s", transcript)
	}
	// Verify Ask mode through the same SSE feed and permission reply used by the Android client.
	// Record only this disposable session, never credentials, login events or an actual user's workspace.
	const shellSession = "ses_000000000003abcdefghijklmn"
	server := httptest.NewServer(m)
	defer server.Close()
	exerciseShell := func(shellSession, message, command, decision string) ([]json.RawMessage, any) {
		t.Helper()
		ctx, cancel := context.WithTimeout(context.Background(), 35*time.Second)
		defer cancel()
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, server.URL+"/api/opencode/x/event", nil)
		if err != nil {
			t.Fatal(err)
		}
		req.Header.Set("Accept", "text/event-stream")
		resp, err := server.Client().Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != 200 {
			t.Fatal("feed unavailable", resp.StatusCode)
		}
		call("/session", fmt.Sprintf(`{"id":%q,"location":{"directory":%q},"model":{"id":"kimi-k3","providerID":"ohmylama"},"permissions":[{"action":"*","resource":"*","effect":"deny"},{"action":"shell","resource":"*","effect":"ask"}]}`, shellSession, home))
		call("/session/"+shellSession+"/prompt", fmt.Sprintf(`{"id":%q,"text":%q}`, message, "Run "+command+" in the shell, then tell me exactly what it printed."))
		var events []json.RawMessage
		answered, finished := false, false
		scan := bufio.NewScanner(resp.Body)
		scan.Buffer(make([]byte, 4096), 1<<20)
		for scan.Scan() {
			if !strings.HasPrefix(scan.Text(), "data:") {
				continue
			}
			line := strings.TrimSpace(strings.TrimPrefix(scan.Text(), "data:"))
			if !strings.Contains(line, shellSession) {
				continue
			}
			var event struct {
				Type string         `json:"type"`
				Data map[string]any `json:"data"`
			}
			if err := json.Unmarshal([]byte(line), &event); err != nil {
				t.Fatal(err)
			}
			events = append(events, json.RawMessage(line))
			if event.Type == "permission.asked" {
				if answered || event.Data["action"] != "shell" || fmt.Sprint(event.Data["resources"]) != "["+command+"]" {
					t.Fatalf("unexpected permission %.395s", line)
				}
				id, ok := event.Data["id"].(string)
				if !ok || id == "" {
					t.Fatalf("missing permission id: %.375s", line)
				}
				call("/session/"+shellSession+"/permission/"+id+"/reply", fmt.Sprintf(`{"decision":%q}`, decision))
				answered = true
			}
			if event.Type == "session.execution.succeeded" || event.Type == "session.execution.failed" || event.Type == "session.execution.interrupted" {
				finished = decision == "reject" || event.Type == "session.execution.succeeded"
				break
			}
		}
		cancel()
		resp.Body.Close()
		history := call("/session/"+shellSession+"/message?limit=20&order=asc", "")["data"]
		raw, _ := json.Marshal(history)
		if !answered || !finished || (decision == "once" && !strings.Contains(string(raw), `"text":"hello-from-shell"`)) {
			t.Fatalf("shell: answered=%v finished=%v events=%d, %.750s", answered, finished, len(events), raw)
		}

		if decision == "reject" && (!strings.Contains(string(raw), `"executed":false`) ||
			!strings.Contains(string(raw), "The user declined this tool call")) {
			t.Fatalf("no recorded tool rejection: %.850s", raw)
		}
		return events, history
	}
	events, history := exerciseShell(shellSession, "msg_000000000004abcdefghijklmn", "echo hello-from-shell", "once")
	if out := os.Getenv("OMC_TEST_RECORD"); out != "" {
		for name, v := range map[string]any{"opencode_events": events, "opencode_history": history} {
			data, err := json.MarshalIndent(v, "", "  ")
			if err != nil {
				t.Fatal(err)
			}
			clean := strings.ReplaceAll(string(data), home, "/project")
			if strings.Contains(clean, "mockMobile") || strings.Contains(clean, "authorization") {
				t.Fatal("unsafe fixture")
			}
			if err := os.WriteFile(filepath.Join(out, name+".json"), []byte(clean+"\n"), 0600); err != nil {
				t.Fatal(err)
			}
		}
	}
	// A one-time approval may not silently grant future shell actions.
	// Make the denial observable on disk instead of trusting a model's response.
	exerciseShell("ses_000000000005abcdefghijklmn", "msg_000000000006abcdefghijklmn", "touch denied.txt", "reject")
	if _, err := os.Stat(filepath.Join(home, "denied.txt")); !errors.Is(err, os.ErrNotExist) {
		t.Fatalf("rejected shell command touched the project, stat error: %v", err)
	}
	m.Stop()
	if got := account()["balance"]; got != 42.35 {
		t.Fatalf("account lost after restart: %v", got)
	}
}
