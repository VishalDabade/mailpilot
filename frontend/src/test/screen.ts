/**
 * jsdom has no layout, so Ant Design's responsive hooks see no breakpoints (= phone). Tests that
 * need the desktop layout call `desktopScreen()`; `phoneScreen()` restores the default.
 */
function mediaList(query: string, width: number): MediaQueryList {
  const min = /min-width:\s*(\d+)px/.exec(query);
  const max = /max-width:\s*(\d+)px/.exec(query);
  const matches =
    (!min || width >= Number(min[1])) && (!max || width <= Number(max[1])) && (!!min || !!max);
  return {
    matches,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  };
}

function screenWidth(width: number) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    configurable: true,
    value: (query: string) => mediaList(query, width),
  });
}

export const desktopScreen = () => screenWidth(1440);
export const phoneScreen = () => screenWidth(375);
