package comparator;

import java.util.Comparator;
import model.Order;

public class AskOrderComparator implements Comparator<Order> {
    @Override
    public int compare(Order o1, Order o2) {
        int priceCmp = Integer.compare(o1.getPrice(), o2.getPrice()); // crescente
        if (priceCmp != 0) {
            return priceCmp;
        }
        return Long.compare(o1.getTimestamp(), o2.getTimestamp()); // più vecchio prima
    }
}
