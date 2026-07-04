-- =============================================
-- 1. SAMPLE DATA SETUP (run this first)
-- =============================================

CREATE TABLE employees (
    emp_id      NUMBER PRIMARY KEY,
    first_name  VARCHAR2(50),
    last_name   VARCHAR2(50),
    department  VARCHAR2(50),
    salary      NUMBER,
    hire_date   DATE,
    manager_id  NUMBER
);

CREATE TABLE sales (
    sale_id     NUMBER PRIMARY KEY,
    emp_id      NUMBER,
    product     VARCHAR2(100),
    amount      NUMBER,
    sale_date   DATE,
    region      VARCHAR2(50)
);

-- Insert sample employees
INSERT INTO employees VALUES (1, 'Alice',   'Johnson',  'IT',          95000,  DATE '2019-03-15', NULL);
INSERT INTO employees VALUES (2, 'Bob',     'Smith',    'IT',          82000,  DATE '2020-07-01', 1);
INSERT INTO employees VALUES (3, 'Carol',   'Williams', 'HR',          78000,  DATE '2018-01-10', NULL);
INSERT INTO employees VALUES (4, 'David',   'Brown',    'Sales',       67000,  DATE '2021-05-20', 3);
INSERT INTO employees VALUES (5, 'Eva',     'Davis',    'Sales',       72000,  DATE '2020-11-03', 3);
INSERT INTO employees VALUES (6, 'Frank',   'Wilson',   'Finance',     91000,  DATE '2017-09-12', NULL);
INSERT INTO employees VALUES (7, 'Grace',   'Taylor',   'Finance',     85000,  DATE '2019-06-25', 6);
INSERT INTO employees VALUES (8, 'Henry',   'Moore',    'IT',          76000,  DATE '2022-02-14', 1);
INSERT INTO employees VALUES (9, 'Irene',   'Anderson', 'Sales',       69000,  DATE '2021-08-30', 3);
INSERT INTO employees VALUES (10,'Jack',    'Thomas',   'HR',          71000,  DATE '2023-01-05', 3);

-- Insert sample sales
INSERT INTO sales VALUES (1,  4, 'Laptop',       1200, DATE '2025-01-10', 'North');
INSERT INTO sales VALUES (2,  4, 'Monitor',       450, DATE '2025-01-22', 'North');
INSERT INTO sales VALUES (3,  5, 'Laptop',       1200, DATE '2025-02-05', 'South');
INSERT INTO sales VALUES (4,  5, 'Keyboard',      120, DATE '2025-02-18', 'South');
INSERT INTO sales VALUES (5,  9, 'Monitor',       450, DATE '2025-03-01', 'East');
INSERT INTO sales VALUES (6,  4, 'Laptop',       1200, DATE '2025-03-15', 'North');
INSERT INTO sales VALUES (7,  5, 'Mouse',          35, DATE '2025-04-02', 'South');
INSERT INTO sales VALUES (8,  9, 'Laptop',       1200, DATE '2025-04-20', 'East');
INSERT INTO sales VALUES (9,  4, 'Keyboard',      120, DATE '2025-05-11', 'West');
INSERT INTO sales VALUES (10, 5, 'Laptop',       1200, DATE '2025-05-25', 'North');
INSERT INTO sales VALUES (11, 9, 'Monitor',       450, DATE '2025-06-08', 'East');
INSERT INTO sales VALUES (12, 4, 'Mouse',          35, DATE '2025-06-19', 'West');

COMMIT;


-- =============================================
-- 2. WINDOW FUNCTIONS — Running total & ranking
-- =============================================
-- Shows: SUM OVER, RANK, ROW_NUMBER
-- Great for LinkedIn — demonstrates analytical SQL

SELECT
    e.first_name || ' ' || e.last_name  AS employee,
    e.department,
    e.salary,
    RANK()       OVER (PARTITION BY e.department ORDER BY e.salary DESC) AS dept_rank,
    ROW_NUMBER() OVER (ORDER BY e.salary DESC)                           AS overall_rank,
    SUM(e.salary) OVER (PARTITION BY e.department ORDER BY e.hire_date
                        ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS running_dept_total
FROM employees e
ORDER BY e.department, e.salary DESC;


-- =============================================
-- 3. PIVOT — Sales by product per region
-- =============================================
-- Shows: PIVOT operator, aggregation

SELECT *
FROM (
    SELECT product, region, amount
    FROM sales
)
PIVOT (
    SUM(amount) FOR region IN ('North' AS North, 'South' AS South, 'East' AS East, 'West' AS West)
)
ORDER BY product;


-- =============================================
-- 4. TOP-N PER GROUP — Best seller per region
-- =============================================
-- Shows: FETCH FIRST, subqueries, GROUP BY

SELECT region, product, total_sales
FROM (
    SELECT
        region,
        product,
        SUM(amount) AS total_sales,
        ROW_NUMBER() OVER (PARTITION BY region ORDER BY SUM(amount) DESC) AS rn
    FROM sales
    GROUP BY region, product
)
WHERE rn = 1
ORDER BY total_sales DESC;


-- =============================================
-- 5. HIERARCHICAL QUERY — Employee org chart
-- =============================================
-- Shows: CONNECT BY, LEVEL, LPAD (Oracle-specific)

SELECT
    LEVEL                                    AS depth,
    LPAD(' ', (LEVEL - 1) * 4) || first_name || ' ' || last_name AS org_chart,
    department,
    salary
FROM employees
START WITH manager_id IS NULL
CONNECT BY PRIOR emp_id = manager_id;


-- =============================================
-- 6. MONTH-OVER-MONTH GROWTH
-- =============================================
-- Shows: LAG, date truncation, percentage calc

SELECT
    TO_CHAR(sale_date, 'YYYY-MM')           AS month,
    SUM(amount)                              AS monthly_sales,
    LAG(SUM(amount)) OVER (ORDER BY TO_CHAR(sale_date, 'YYYY-MM')) AS prev_month_sales,
    ROUND(
        (SUM(amount) - LAG(SUM(amount)) OVER (ORDER BY TO_CHAR(sale_date, 'YYYY-MM')))
        / NULLIF(LAG(SUM(amount)) OVER (ORDER BY TO_CHAR(sale_date, 'YYYY-MM')), 0) * 100,
        2
    ) AS growth_pct
FROM sales
GROUP BY TO_CHAR(sale_date, 'YYYY-MM')
ORDER BY month;


-- =============================================
-- 7. DEPARTMENT STATS WITH MULTIPLE AGGREGATIONS
-- =============================================
-- Shows: GROUP BY, HAVING, CASE, multiple aggregates

SELECT
    department,
    COUNT(*)                                    AS headcount,
    ROUND(AVG(salary), -3)                      AS avg_salary,
    MAX(salary) - MIN(salary)                   AS salary_range,
    COUNT(CASE WHEN hire_date >= DATE '2021-01-01' THEN 1 END) AS hired_since_2021,
    ROUND(MAX(salary) / NULLIF(MIN(salary), 0), 2) AS pay_equity_ratio
FROM employees
GROUP BY department
HAVING COUNT(*) >= 2
ORDER BY avg_salary DESC;


-- =============================================
-- 8. MERGE (UPSERT) — Sync example
-- =============================================
-- Shows: MERGE INTO — very common in real ETL work

MERGE INTO employees e
USING (
    SELECT 11 AS emp_id, 'Karen' AS first_name, 'Lee' AS last_name,
           'IT' AS department, 88000 AS salary, DATE '2024-06-01' AS hire_date, 1 AS manager_id
    FROM DUAL
) src ON (e.emp_id = src.emp_id)
WHEN MATCHED THEN
    UPDATE SET e.salary = src.salary, e.department = src.department
WHEN NOT MATCHED THEN
    INSERT (emp_id, first_name, last_name, department, salary, hire_date, manager_id)
    VALUES (src.emp_id, src.first_name, src.last_name, src.department, src.salary, src.hire_date, src.manager_id);

-- Verify
SELECT * FROM employees WHERE emp_id = 11;


-- =============================================
-- CLEANUP (run when done)
-- =============================================
-- DROP TABLE sales;
-- DROP TABLE employees;
