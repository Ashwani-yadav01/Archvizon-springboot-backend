package com.archvizon.service.interfaces;

import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Project;
import com.archvizon.entity.Workspace;

import java.util.List;

public interface InvoiceService {

    byte[] generateProjectInvoicePdf(Project project, List<ChangeOrder> changeOrders, Workspace workspace, String ownerName);
}
