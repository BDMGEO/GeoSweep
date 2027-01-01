const minimumLabelZoom = 6;

export function configureMapLabels(map) {
  for (const layer of map.getStyle().layers) {
    if (layer.type !== "symbol" || !layer.layout?.["text-field"]) continue;
    map.setLayoutProperty(layer.id, "text-allow-overlap", false);
    map.setLayoutProperty(layer.id, "text-ignore-placement", false);
    map.setLayoutProperty(layer.id, "text-padding", 5);
    const minzoom = Math.max(layer.minzoom ?? 0, minimumLabelZoom);
    const maxzoom = layer.maxzoom ?? 24;
    if (minzoom < maxzoom) map.setLayerZoomRange(layer.id, minzoom, maxzoom);
    else map.setLayoutProperty(layer.id, "visibility", "none");
  }
}
