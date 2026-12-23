import { Outlet, useLocation } from "@tanstack/react-router";
import { Database, KeyRound, Search, Users } from "lucide-react";
import {
  AdminWorkspace,
  AppShellHeader,
  AppShellSidebar,
  ParticipantDirectoryProvider,
  SidebarInset,
  SidebarProvider,
  Toaster,
  type NavGroup,
} from "@eunomia/ui";
import { useCallback } from "react";
import { useFederation, useSelfId } from "../data/federation";

declare module "@tanstack/react-router" {
  interface HistoryState {
    fromAllDatasets?: boolean;
  }
}

const NAV_GROUPS: NavGroup[] = [
  {
    title: "Federated Catalog",
    items: [
      { title: "Catalog Browser", url: "/catalog", icon: Search },
      { title: "All datasets", url: "/datasets", icon: Database },
    ],
  },
  {
    title: "Registry",
    items: [
      { title: "Participants", url: "/participants", icon: Users },
      { title: "Grants", url: "/grants", icon: KeyRound },
    ],
  },
];

/** Names of participants for ParticipantLabel, from the authority's list. */
function Directory({ children }: { children: React.ReactNode }) {
  const federation = useFederation();
  const selfId = useSelfId();
  const resolve = useCallback(
    (id: string) => {
      const found = federation.state === "ok" ? federation.participants.find((p) => p.id === id) : undefined;
      return { nick: found?.nick, isSelf: id === selfId };
    },
    [federation, selfId],
  );
  return <ParticipantDirectoryProvider value={resolve}>{children}</ParticipantDirectoryProvider>;
}

/** The console layout of the ds-protocol admin: sidebar, breadcrumb header and the page. */
export function Shell() {
  const fromAllDatasets = useLocation({
    select: (l) => !!l.state.fromAllDatasets && l.pathname.includes("/dataset/"),
  });
  return (
    <Directory>
      <SidebarProvider>
        <AppShellSidebar
          productName="Federated Catalog"
          homeTo="/catalog"
          navGroups={NAV_GROUPS}
          // A dataset opened from "All datasets" lives under /catalog; the sidebar keeps its own entry.
          activePath={fromAllDatasets ? "/datasets" : undefined}
        />
        <SidebarInset>
          <AppShellHeader routeLabels={{
              catalog: "Catalog Browser",
              datasets: "All datasets",
              participants: "Participants",
              grants: "Grants",
            }} />
          <AdminWorkspace>
            <Outlet />
          </AdminWorkspace>
        </SidebarInset>
      </SidebarProvider>
      <Toaster richColors />
    </Directory>
  );
}
