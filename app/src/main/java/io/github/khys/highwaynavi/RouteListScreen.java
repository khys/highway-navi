package io.github.khys.highwaynavi;

import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

/** Car-side sample-route picker. */
public final class RouteListScreen extends Screen {
    public RouteListScreen(CarContext carContext) {
        super(carContext);
        DiagLog.observeScreen(this, "RouteListScreen");
    }

    @Override
    public Template onGetTemplate() {
        CarContext context = getCarContext();
        ItemList.Builder list = new ItemList.Builder();
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            list.addItem(new Row.Builder()
                    .setTitle(route.title)
                    .addText(route.routeLine)
                    .setOnClickListener(() -> {
                        DiagLog.log(context, "car",
                                "RouteListScreen tap route=" + route.id);
                        Settings.setRouteId(context, route.id);
                        getScreenManager().push(
                                new RouteScreen(context, route, 0));
                    })
                    .build());
        }
        DiagLog.log(context, "car", "RouteListScreen template=ListTemplate rows="
                + SampleRoutes.ALL.size()
                + " selected=" + Settings.routeId(context));
        return new ListTemplate.Builder()
                .setTitle("高速SA・JCTナビ（試作）")
                .setHeaderAction(Action.APP_ICON)
                .setSingleList(list.build())
                .setActionStrip(new ActionStrip.Builder()
                        .addAction(new Action.Builder()
                                .setTitle("記録")
                                .setOnClickListener(() -> CarToast.makeText(context,
                                        DiagLog.recordMarker(context,
                                                "RouteListScreen",
                                                ConstraintManager
                                                        .CONTENT_LIMIT_TYPE_LIST),
                                        CarToast.LENGTH_LONG).show())
                                .build())
                        .build())
                .build();
    }
}
