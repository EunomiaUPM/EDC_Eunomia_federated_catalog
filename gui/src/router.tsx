import { createRootRouteWithContext, createRoute, createRouter, Outlet, redirect } from "@tanstack/react-router";
import type { QueryClient } from "@tanstack/react-query";
import { GeneralErrorComponent, pathIdParams } from "@eunomia/ui";
import { Shell } from "./components/Shell";
import { CatalogBrowser } from "./pages/CatalogBrowser";
import { ParticipantCatalog } from "./pages/ParticipantCatalog";
import { DatasetPage } from "./pages/DatasetPage";
import { AllDatasets } from "./pages/AllDatasets";
import { Participants } from "./pages/Participants";
import { Grants } from "./pages/Grants";

const rootRoute = createRootRouteWithContext<{ queryClient: QueryClient }>()({
  component: Shell,
  errorComponent: GeneralErrorComponent,
});

// Same paths as the ds-protocol console, so the @eunomia/ui breadcrumb reads them the same way.
const homeRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/",
  beforeLoad: () => {
    throw redirect({ to: "/catalog" });
  },
});

const browserRoute = createRoute({ getParentRoute: () => rootRoute, path: "/catalog", component: CatalogBrowser });

// The breadcrumb links the `participant` segment; it has no page of its own.
const participantListRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/catalog/participant",
  beforeLoad: () => {
    throw redirect({ to: "/catalog" });
  },
});

// DIDs go base64url-encoded in the path, as in the ds-protocol console.
const participantsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/catalog/participant/$participantId",
  params: pathIdParams("participantId"),
  component: Outlet,
});

const participantIndexRoute = createRoute({
  getParentRoute: () => participantsRoute,
  path: "/",
  component: ParticipantCatalog,
});

const datasetRoute = createRoute({
  getParentRoute: () => participantsRoute,
  path: "/dataset/$datasetId",
  component: DatasetPage,
});

const datasetsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/datasets",
  validateSearch: (search: Record<string, unknown>): { participant?: string } =>
    typeof search.participant === "string" && search.participant ? { participant: search.participant } : {},
  component: AllDatasets,
});

const registryRoute = createRoute({ getParentRoute: () => rootRoute, path: "/participants", component: Participants });

const grantsRoute = createRoute({ getParentRoute: () => rootRoute, path: "/grants", component: Grants });

const routeTree = rootRoute.addChildren([
  homeRoute,
  browserRoute,
  participantListRoute,
  participantsRoute.addChildren([participantIndexRoute, datasetRoute]),
  datasetsRoute,
  registryRoute,
  grantsRoute,
]);

export const createAppRouter = (queryClient: QueryClient) =>
  createRouter({
    routeTree,
    basepath: import.meta.env.BASE_URL,
    context: { queryClient },
    defaultPreload: "intent",
    defaultErrorComponent: GeneralErrorComponent,
  });

declare module "@tanstack/react-router" {
  interface Register {
    router: ReturnType<typeof createAppRouter>;
  }
}
